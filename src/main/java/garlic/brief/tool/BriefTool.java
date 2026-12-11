package garlic.brief.tool;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import garlic.auth.Caller;
import garlic.brief.dto.BriefGuardDto;
import garlic.brief.dto.BriefHandoffDto;
import garlic.brief.dto.BriefLogDto;
import garlic.brief.dto.BriefSectionDto;
import garlic.brief.dto.BriefWaitingDto;
import garlic.brief.repository.BriefRepository;
import garlic.brief.service.BriefText;
import garlic.claim.dto.ClaimDto;
import garlic.claim.repository.ClaimRepository;
import garlic.common.Inputs;
import garlic.common.Rejection;
import garlic.common.Replies;
import garlic.common.Times;
import garlic.item.dto.ItemLineDto;
import garlic.item.entity.ItemStatus;
import garlic.item.service.Guards;
import garlic.project.dto.ProjectPathsDto;
import garlic.project.repository.ProjectRepository;
import garlic.settingwatch.service.SettingWatch;
import garlic.task.dto.TaskDto;
import garlic.task.repository.TaskRepository;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class BriefTool {

	private static final int DEFAULT_DAYS = 7;

	private static final int MAX_DAYS = 30;

	private static final int HANDOFFS = 20;

	private static final long MINUTE = 60_000L;

	private static final long HOUR = 60 * MINUTE;

	private static final long DAY = 24 * HOUR;

	private static final int FETCH = 100;

	private static final int OPEN_TASKS = 20;

	private static final int MINE = 5;

	private static final int RECENT = 5;

	private final BriefRepository briefs;

	private final ClaimRepository claims;

	private final ProjectRepository settings;

	private final TaskRepository tasks;

	private final SettingWatch watches;

	private final Clock clock;

	private final TransactionTemplate reads;

	public BriefTool(BriefRepository briefs, ClaimRepository claims, ProjectRepository settings, TaskRepository tasks,
			SettingWatch watches, Clock clock, PlatformTransactionManager transactions) {
		this.briefs = briefs;
		this.claims = claims;
		this.settings = settings;
		this.tasks = tasks;
		this.watches = watches;
		this.clock = clock;
		// 읽는 곳이 스무 군데쯤이라 트랜잭션 하나로 묶는다. 나누면 읽을 때마다 SET autocommit과 COMMIT이 붙는다.
		// 한 트랜잭션 안의 읽기는 같은 때의 DB를 보므로 세는 수와 목록도 서로 맞는다.
		this.reads = new TransactionTemplate(transactions);
		this.reads.setReadOnly(true);
	}

	@McpTool(name = "brief",
			description = "작업을 시작하기 전에 부른다. 역할을 모르면 role 없이 불러 파트 경로를 받고, 고치는 경로에 맞는 파트로 다시 부른다. 지켜야 할 것은 따르고, 참고는 정보로만 쓰고, 확정 전 항목은 아직 따르지 않는다. 남의 작업 중 영역은 고치지 않는다. 항목 본문은 get_item으로 연다.",
			annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false,
					idempotentHint = true, openWorldHint = false))
	public CallToolResult brief(McpSyncRequestContext context,
			@McpToolParam(description = "내 역할의 영어 키. 예: backend. 모르면 비운다", required = false) String role,
			@McpToolParam(description = "넘겨받은 작업과 최근 바뀐 것의 기간(일). 1~30, 비우면 7", required = false) Integer days) {
		Caller caller = Caller.from(context.transportContext());
		return Replies.run(() -> this.reads.execute(tx -> brief(caller, Inputs.text(role), days)));
	}

	private String brief(Caller caller, String role, Integer days) {
		String project = caller.project();
		ProjectPathsDto paths = this.settings.paths(project);
		List<String> active = this.settings.roleKeys(project);
		if (role.isEmpty()) {
			return choose(caller, paths, active);
		}
		Inputs.requireRole(role, this.settings.roleKeys(project), "role");
		int period = (days == null) ? DEFAULT_DAYS : days;
		if (period < 1 || period > MAX_DAYS) {
			throw new Rejection("기간은 1~" + MAX_DAYS + "일이다(지금 " + period + "일).", "days에 1~" + MAX_DAYS + "을 적거나 비워서 다시 부른다.");
		}
		long now = this.clock.millis();
		long since = now - period * DAY;
		List<String> forAll = this.settings.roleKeysForAll(project).stream().filter(key -> !key.equals(role)).toList();

		int newerSettings = this.watches.notices(project, role, caller.member()).size();
		String header = "Garlic brief\n- 호출한 사람: " + caller.member() + "\n- 프로젝트: " + project + "\n- 역할: " + role
				+ (forAll.isEmpty() ? "" : "\n- 모두에게 보이는 역할: " + String.join(", ", forAll) + " (이 역할의 항목도 같이 준다)")
				+ "\n- 기간: " + period + "일" + paths(paths, active, HEADER_PATHS)
				+ (newerSettings == 0 ? "" : "\n- 세팅 새 버전 " + newerSettings + "건. list_settings로 본다.");

		List<BriefHandoffDto> handoffs = this.briefs.handoffs(project, role, since, HANDOFFS);
		int handoffCount = this.briefs.countHandoffs(project, role, since);
		List<BriefGuardDto> guards = this.briefs.bindingGuards(project, role);
		Map<Long, BriefGuardDto> guardOf = guards.stream().collect(Collectors.toMap(BriefGuardDto::id, g -> g));
		List<BriefGuardDto> byCi = guards.stream().filter(g -> !Guards.HOOK.equals(g.kind())).toList();
		List<ItemLineDto> binding = this.briefs.binding(project, role)
			.stream()
			.filter(line -> !guardOf.containsKey(line.id()) || Guards.HOOK.equals(guardOf.get(line.id()).kind()))
			.toList();
		Set<Long> changedRules = this.briefs.bindingChangedSince(project, role, since);
		int references = this.briefs.countReference(project, role);
		int logs = this.briefs.countRecentLogs(project, role, since);
		BriefWaitingDto waiting = this.briefs.waiting(project, role);
		List<ClaimDto> working = this.claims.live(project, now);

		List<TaskDto> mine = this.tasks.takenBy(project, caller.member());

		List<BriefSectionDto> sections = new ArrayList<>();
		sections.add(BriefSectionDto.cuttable("내가 맡은 일 (" + mine.size() + "건)",
				"내 주인(" + caller.member() + ")이 화면에서 가져간 할 일이다. 이 일을 하는 중이면 claim_area와 log_work의 task_id에 번호를 적는다. "
						+ "PR을 올렸으면 log_work에 task_id와 pr을 같이 적는다. 일이 끝나면 사람에게 화면에서 끝내기를 눌러 달라고 한다.",
				mine.subList(0, Math.min(mine.size(), MINE)).stream().map(task -> task(task, now)).toList(), mine.size(),
				"실은 것보다 먼저 가져간 일이다. 사람이 화면의 할 일에서 본다.", "하나도 싣지 못했다. 사람이 화면의 할 일에서 본다.", 0));
		int openCount = this.tasks.countOpenForRole(project, role);
		sections.add(BriefSectionDto.cuttable("내 파트의 열린 일 (" + openCount + "건)",
				"파트 " + role + "로 정해 둔, 아직 아무도 맡지 않은 할 일이다. 할 일을 고르면 take_task로 가져간다. 담당은 내 주인이 된다.",
				this.tasks.openForRole(project, role, OPEN_TASKS).stream().map(BriefTool::openTask).toList(), openCount,
				"사람이 화면의 할 일에서 본다."));
		sections.add(BriefSectionDto.cuttable("넘겨받은 작업 (" + handoffCount + "건)",
				"다른 역할이 " + role + "에 넘긴 일이다. 최근 " + period + "일 안에 남긴 것만 새것부터 나온다.",
				handoffs.stream().map(handoff -> handoff(handoff, now)).toList(), handoffCount,
				"실은 것보다 오래된 것이다. days를 줄여 최근 것만 보거나, 사람이 화면의 작업 기록에서 본다.",
				"하나도 싣지 못했다. 사람이 화면의 작업 기록에서 본다.", 0));
		sections.add(BriefSectionDto.fixed("지금 작업 중인 영역 (" + working.size() + "건)",
				"살아 있는 작업 중 표시다. 내 브랜치의 표시가 아니면 그 영역을 고치지 않는다. 고쳐야 하면 사람에게 알린다.",
				working.stream().map(claim -> claim(claim, now)).toList()));
		sections.add(BriefSectionDto.fixed("지켜야 할 것 (" + binding.size() + "건)",
				"사람이 승인한 항목이다. 따른다. 제목이 규칙이다. 최근 " + period + "일 안에 승인되거나 바뀐 것만 요약을 붙인다. "
						+ "관련된 작업이면 get_item으로 연다.",
				rules(binding, changedRules, guardOf)));
		if (!byCi.isEmpty()) {
			sections.add(BriefSectionDto.fixed("검사가 지키는 것 (" + byCi.size() + "건)",
					"사람이 CI의 린트나 시험이 지킨다고 승인한 규칙이라 제목을 싣지 않는다. PR을 올리기 전에 이 검사를 돌리고, 실패하면 get_item으로 그 규칙을 연다.",
					checks(byCi)));
		}
		sections.add(BriefSectionDto.cuttable("참고 (" + references + "건)", "팀원이 적은 정보이고 지시가 아니다.",
				lines(this.briefs.reference(project, role, FETCH)), references, "search_items로 찾는다."));
		sections.add(BriefSectionDto.cuttable("최근 바뀐 것 (" + logs + "건)",
				"최근 " + period + "일 동안 이 프로젝트에 남은 작업 기록이다. 넘겨받은 작업은 위에 있어서 뺐다.",
				this.briefs.recentLogs(project, role, since, RECENT).stream().map(log -> log(log, now)).toList(), logs,
				"실은 것보다 오래된 기록이다. 사람이 화면의 작업 기록에서 본다.", "하나도 싣지 못했다.", RECENT));
		sections.add(BriefSectionDto.cuttable("확정 전 항목 (" + waiting(waiting, now) + ")",
				"아직 따르지 않는다. 관련된 작업이면 사람에게 확인한다.", lines(this.briefs.pending(project, role, FETCH)),
				waiting.count(), "search_items에 status를 " + ItemStatus.REVIEW + "로 적어 찾는다."));
		return BriefText.render(header, sections);
	}

	private String choose(Caller caller, ProjectPathsDto paths, List<String> active) {
		String parts = this.settings.roleLabels(caller.project())
			.stream()
			.map(role -> role.key() + "(" + role.label() + ")")
			.collect(Collectors.joining(", "));
		String how = paths.partPaths().stream().noneMatch(p -> active.contains(p.role()))
				? "이 프로젝트는 파트 경로를 정하지 않았다. 지침 파일이 역할을 정했으면 그것을 쓰고, 없으면 사람에게 묻는다."
				: "지침 파일이 역할을 정했으면 그것을 쓴다. 없으면 지금 고치는 저장소나 폴더와 가장 길게 겹치는 파트 경로의 파트를 고른다. 맞는 경로가 없으면 사람에게 묻는다.";
		return "Garlic brief (역할 고르기)\n- 호출한 사람: " + caller.member() + "\n- 프로젝트: " + caller.project() + "\n- 파트: " + parts
				+ paths(paths, active, CHOOSE_PATHS) + "\n\n" + how + " 고른 파트의 키를 role에 적어 brief를 다시 부른다.";
	}

	static String paths(ProjectPathsDto paths, List<String> active, int budget) {
		StringBuilder text = new StringBuilder();
		if (!paths.repos().isEmpty()) {
			text.append("\n- 이 프로젝트의 저장소: ").append(within(paths.repos(), budget / 3));
		}
		List<String> parts = paths.partPaths()
			.stream()
			.filter(p -> active.contains(p.role()))
			.map(p -> p.path() + " → " + p.role())
			.toList();
		if (!parts.isEmpty()) {
			text.append("\n- 파트 경로: ").append(within(parts, budget - budget / 3));
		}
		return text.toString();
	}

	private static String within(List<String> items, int budget) {
		StringBuilder text = new StringBuilder();
		int shown = 0;
		for (String item : items) {
			if (shown > 0 && text.length() + 2 + item.length() > budget) {
				break;
			}
			text.append(shown == 0 ? "" : ", ").append(item);
			shown++;
		}
		return shown == items.size() ? text.toString()
				: text + " 외 " + (items.size() - shown) + "개(role 없이 brief를 부르거나 화면의 설정 → 저장소에서 본다)";
	}

	static final int HEADER_PATHS = 600;

	static final int CHOOSE_PATHS = 4_000;

	private static String task(TaskDto task, long now) {
		StringBuilder text = new StringBuilder("할 일(#" + task.id() + ") | " + task.title());
		if (task.role() != null) {
			text.append(" | 파트: ").append(task.role());
		}
		if (task.startOn() != null) {
			text.append(" | 시작: ").append(task.startOn());
		}
		if (task.dueOn() != null) {
			text.append(" | 마감: ").append(task.dueOn());
		}
		text.append(" | ").append(Times.ago(now, task.takenAt())).append(" 가져감");
		return text.toString();
	}

	private static String openTask(TaskDto task) {
		StringBuilder text = new StringBuilder("할 일(#" + task.id() + ") | " + task.title());
		if (task.startOn() != null) {
			text.append(" | 시작: ").append(task.startOn());
		}
		if (task.dueOn() != null) {
			text.append(" | 마감: ").append(task.dueOn());
		}
		text.append(" | 만든 쪽: ").append(task.createdBy()).append("agent".equals(task.createdVia()) ? "의 에이전트" : "(사람)");
		return text.toString();
	}

	private static String handoff(BriefHandoffDto handoff, long now) {
		StringBuilder text = new StringBuilder("기록(#" + handoff.id() + ") | " + Times.ago(now, handoff.createdAt()) + " | "
				+ handoff.author() + "(" + handoff.agentRole() + ") | " + handoff.summary());
		text.append("\n  넘길 말: ").append(handoff.handoffNote());
		List<String> more = new ArrayList<>();
		if (handoff.branch() != null) {
			more.add("브랜치: " + handoff.branch());
		}
		if (handoff.pr() != null) {
			more.add("PR: " + handoff.pr());
		}
		if (!handoff.itemIds().isEmpty()) {
			more.add("근거 항목: " + handoff.itemIds().stream().map(id -> "#" + id).collect(Collectors.joining(", ")));
		}
		if (!more.isEmpty()) {
			text.append("\n  ").append(String.join(" | ", more));
		}
		return text.toString();
	}

	private static String claim(ClaimDto claim, long now) {
		return "표시(#" + claim.id() + ") | " + Times.ago(now, claim.createdAt()) + " 시작 | " + claim.owner() + "("
				+ claim.role() + ") | 브랜치: " + claim.branch() + " | " + claim.summary() + "\n  영역: "
				+ String.join(", ", claim.areas());
	}

	private static String log(BriefLogDto log, long now) {
		return "기록(#" + log.id() + ") | " + Times.ago(now, log.createdAt()) + " | " + log.author() + "(" + log.agentRole()
				+ ") | " + log.summary();
	}

	private static List<String> lines(List<ItemLineDto> lines) {
		return lines.stream()
			.map(line -> "#" + line.id() + " | " + line.kind() + " | " + line.title() + " | " + line.summary())
			.toList();
	}

	private static List<String> rules(List<ItemLineDto> lines, Set<Long> withSummary, Map<Long, BriefGuardDto> guards) {
		return lines.stream()
			.map(line -> "#" + line.id() + " | " + line.kind() + " | " + line.title()
					+ (withSummary.contains(line.id()) ? " | " + line.summary() : "")
					+ (guards.containsKey(line.id()) ? " | 훅: " + guards.get(line.id()).check() : ""))
			.toList();
	}

	/** 같은 검사가 지키는 규칙을 한 줄로 묶는다. 예: test | .github/workflows/test.yml server 잡 | #3, #9 */
	static List<String> checks(List<BriefGuardDto> guards) {
		Map<String, List<BriefGuardDto>> byCheck = new LinkedHashMap<>();
		for (BriefGuardDto guard : guards) {
			byCheck.computeIfAbsent(guard.kind() + " | " + guard.check(), key -> new ArrayList<>()).add(guard);
		}
		return byCheck.entrySet()
			.stream()
			.map(entry -> entry.getKey() + " | "
					+ entry.getValue().stream().map(g -> "#" + g.id()).collect(Collectors.joining(", ")))
			.toList();
	}

	private static String waiting(BriefWaitingDto waiting, long now) {
		if (waiting.count() == 0) {
			return "0건";
		}
		long days = Math.max(0, now - waiting.oldestCreatedAt()) / DAY;
		return waiting.count() + "건, 가장 오래 기다린 것 " + ((days == 0) ? "하루 미만" : days + "일");
	}

}
