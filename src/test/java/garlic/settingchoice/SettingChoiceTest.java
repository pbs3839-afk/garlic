package garlic.settingchoice;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;

import javax.sql.DataSource;

import garlic.McpTestClient;
import garlic.McpTestClient.ToolResult;
import garlic.TestDb;
import garlic.TestItems;
import garlic.TestTeam;
import garlic.item.dto.ReviewApproveRequest;
import garlic.item.service.ApprovalService;
import garlic.login.controller.Browser;
import garlic.settingchoice.dto.SettingUseRequest;
import garlic.settingchoice.service.SettingChoiceService;
import garlic.settingwatch.service.RemoteRelease;
import garlic.settingwatch.service.SettingWatch;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = { "garlic.login.fake=true",
		"garlic.auth.limit.max-failures=0", "garlic.tokens=kim:test-token-kim:c1|c2|c3|c4|c5|c6" })
class SettingChoiceTest {

	private static final String KIM = "test-token-kim";

	private static final String NOTES = "https://github.com/acme/skill/releases/tag/v0.7.0";

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private DataSource dataSource;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private SettingWatch watch;

	@Autowired
	private ApprovalService approvals;

	@Autowired
	private SettingChoiceService choices;

	private McpTestClient mcp;

	@BeforeEach
	void 클라이언트를_만든다() {
		this.mcp = new McpTestClient(this.port);
	}

	@Test
	void 필수와_선택을_나눠_주고_고른_선택_세팅만_본문까지_준다() throws Exception {
		String session = project("c1");
		long required = approved("c1", session, "team-writing 스킬", "출처: .claude/skills/team-writing", "common");
		long impeccable = approved("c1", session, "impeccable 스킬", "출처: impeccable 본문", "backend");
		long taste = approved("c1", session, "taste-skill 스킬", "출처: taste 본문", "backend");
		long lint = approved("c1", session, "lint 스킬", "출처: lint 본문", "backend");
		long waiting = setting("c1", session, "아직 스킬", "출처: 검토 중", "backend");
		long polish = group("c1", "화면 다듬기", "one");
		optional("c1", impeccable, polish);
		optional("c1", taste, polish);
		optional("c1", lint, null);

		String before = list("c1", session, "backend");

		assertThat(before).startsWith("AI 세팅 1건 (프로젝트: c1, 역할: backend)")
			.contains("필수 세팅 1건. 이 역할의 모두가 쓴다.")
			.contains("세팅(#" + required + ") | team-writing 스킬 | 역할: common")
			.contains("출처: .claude/skills/team-writing")
			.doesNotContain("내가 고른 선택 세팅")
			.contains("골라 쓸 수 있는 선택 세팅 3건. 팀원이 각자 골라 쓰는 후보라 아직 쓰지 않는다. 사람이 고르라고 할 때만 pick_setting으로 고른다.\n"
					+ "묶음: 화면 다듬기 (하나만 고른다)\n"
					+ "  #" + impeccable + " | impeccable 스킬 | 역할: backend | 시험용 요약.\n"
					+ "  #" + taste + " | taste-skill 스킬 | 역할: backend | 시험용 요약.\n"
					+ "묶음 없음\n"
					+ "  #" + lint + " | lint 스킬 | 역할: backend | 시험용 요약.\n")
			.doesNotContain("impeccable 본문")
			.contains("승인 전 1건.")
			.contains("#" + waiting + " | setting | 아직 스킬");
		assertThat(before.indexOf("필수 세팅")).isLessThan(before.indexOf("골라 쓸 수 있는 선택 세팅"));
		assertThat(before.indexOf("골라 쓸 수 있는 선택 세팅")).isLessThan(before.indexOf("승인 전 1건"));

		ToolResult picked = pick("c1", session, impeccable, true);
		assertThat(picked.isError()).as(picked.text()).isFalse();
		assertThat(picked.text()).startsWith("골랐다: 세팅(#" + impeccable + ") impeccable 스킬. 고른 사람은 내 주인(kim)이다.")
			.contains("묶음: 화면 다듬기 (하나만 고른다)");

		String after = list("c1", session, "backend");
		assertThat(after).startsWith("AI 세팅 2건 (프로젝트: c1, 역할: backend)")
			.contains("내가 고른 선택 세팅 1건. 내 주인(kim)이 골라 쓰기로 한 세팅이다.")
			.contains("세팅(#" + impeccable + ") | impeccable 스킬 | 역할: backend\n  요약: 시험용 요약.\n"
					+ "  묶음: 화면 다듬기 (하나만 고른다)\n  본문:\n    출처: impeccable 본문")
			.contains("골라 쓸 수 있는 선택 세팅 2건.")
			.contains("묶음: 화면 다듬기 (하나만 고른다. 내가 고른 것: #" + impeccable + ")\n  #" + taste + " | taste-skill");
		assertThat(after.indexOf("필수 세팅")).isLessThan(after.indexOf("내가 고른 선택 세팅"));
		assertThat(after.indexOf("내가 고른 선택 세팅")).isLessThan(after.indexOf("골라 쓸 수 있는 선택 세팅"));
	}

	@Test
	void 하나만_고르는_묶음에서_다른_것을_고르면_앞의_것이_풀리고_여러_개_묶음은_둘_다_남는다() throws Exception {
		String session = project("c2");
		long first = approved("c2", session, "첫째 스킬", "출처: 1", "backend");
		long second = approved("c2", session, "둘째 스킬", "출처: 2", "backend");
		long many1 = approved("c2", session, "여럿 하나 스킬", "출처: 3", "backend");
		long many2 = approved("c2", session, "여럿 둘 스킬", "출처: 4", "backend");
		long required = approved("c2", session, "필수 스킬", "출처: 5", "backend");
		long waiting = setting("c2", session, "검토 중 스킬", "출처: 6", "backend");
		long one = group("c2", "하나만", "one");
		long several = group("c2", "여럿", "many");
		optional("c2", first, one);
		optional("c2", second, one);
		optional("c2", many1, several);
		optional("c2", many2, several);

		assertThat(pick("c2", session, first, true).isError()).isFalse();
		ToolResult swapped = pick("c2", session, second, true);
		assertThat(swapped.text()).contains("같은 묶음에서 앞에 고른 것을 풀었다: #" + first);
		assertThat(picked("c2", "kim")).containsExactly(second);

		assertThat(pick("c2", session, many1, true).isError()).isFalse();
		ToolResult both = pick("c2", session, many2, true);
		assertThat(both.text()).doesNotContain("앞에 고른 것을 풀었다");
		assertThat(picked("c2", "kim")).containsExactly(second, many1, many2);

		ToolResult released = pick("c2", session, second, false);
		assertThat(released.text()).startsWith("풀었다: 세팅(#" + second + ")");
		assertThat(picked("c2", "kim")).containsExactly(many1, many2);

		long front = approved("c2", session, "화면 쪽 스킬", "출처: 7", "frontend");
		optional("c2", front, one);
		assertThat(pick("c2", session, front, true).isError()).isFalse();
		assertThat(list("c2", session, "backend")).contains("묶음: 하나만 (하나만 고른다. 내가 고른 것: #" + front + ")\n");

		assertThat(pick("c2", session, required, true).text()).startsWith("거절: 필수 세팅이다(#" + required + ").");
		assertThat(pick("c2", session, waiting, true).text()).startsWith("거절: 승인되지 않았거나 폐기된 세팅이다");
		assertThat(pick("c2", session, 999_999, true).text()).startsWith("거절: 이 프로젝트에 없는 세팅 번호다");
	}

	@Test
	void 하나만_고르는_묶음에서_같은_사람이_동시에_둘을_골라도_하나만_남는다() throws Exception {
		String session = project("c5");
		long first = approved("c5", session, "동시 첫째 스킬", "출처: 1", "backend");
		long second = approved("c5", session, "동시 둘째 스킬", "출처: 2", "backend");
		long one = group("c5", "동시 묶음", "one");
		optional("c5", first, one);
		optional("c5", second, one);

		for (int round = 0; round < 10; round++) {
			CyclicBarrier start = new CyclicBarrier(2);
			CompletableFuture<?> a = CompletableFuture.runAsync(() -> pickTogether(start, first));
			CompletableFuture<?> b = CompletableFuture.runAsync(() -> pickTogether(start, second));
			CompletableFuture.allOf(a, b).join();
			assertThat(picked("c5", "kim")).as("round " + round).hasSize(1);
		}
	}

	@Test
	void 묶음으로_옮기기와_고르기가_동시에_와도_하나만_고르는_묶음에는_하나만_남는다() throws Exception {
		String session = project("c6");
		long one = group("c6", "옮길 묶음", "one");
		for (int round = 0; round < 10; round++) {
			long moving = approved("c6", session, "옮기는 스킬 " + round, "출처: 1", "backend");
			long staying = approved("c6", session, "남는 스킬 " + round, "출처: 2", "backend");
			optional("c6", moving, null);
			optional("c6", staying, one);
			this.jdbc.update("UPDATE setting_picks SET picked = 0 WHERE project = 'c6'");
			this.choices.pick("c6", "kim", moving, true, SettingChoiceService.VIA_AGENT);
			CyclicBarrier start = new CyclicBarrier(2);
			CompletableFuture<?> move = CompletableFuture.runAsync(() -> {
				await(start);
				this.choices.setUse("c6", moving, new SettingUseRequest("optional", one), "lead");
			});
			CompletableFuture<?> pick = CompletableFuture.runAsync(() -> {
				await(start);
				this.choices.pick("c6", "kim", staying, true, SettingChoiceService.VIA_AGENT);
			});
			CompletableFuture.allOf(move, pick).join();
			assertThat(this.jdbc.queryForObject("SELECT count(*) FROM setting_picks p JOIN setting_options o "
					+ "ON o.item_id = p.item_id WHERE p.project = 'c6' AND p.person = 'kim' AND p.picked = 1 AND o.group_id = ?",
					Long.class, one)).as("round " + round).isEqualTo(1);
		}
	}

	@Test
	void 화면의_잘못된_쓰임과_묶음은_거절한다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "cbad");
		TestTeam other = TestTeam.make(this.port, "cother");
		String base = "/api/projects/cbad/setting-choices";
		long otherGroup = ok(other.han().post("/api/projects/cother/setting-choices/groups",
				Map.of("label", "남의 묶음", "pick", "one"))).get("groups").get(0).get("id").asLong();
		ok(team.han().post(base + "/groups", Map.of("label", "우리 묶음", "pick", "many")));
		long approvedOne = proposed(team, "cbad", "승인된 스킬");
		approveOnScreen(team, "cbad", approvedOne, Map.of("mode", "required"));
		long waiting = proposed(team, "cbad", "검토 중 스킬");

		assertThat(status(team.han().post(base + "/items/" + approvedOne + "/use",
				Map.of("mode", "optional", "groupId", otherGroup)))).isEqualTo(404);
		assertThat(status(team.han().post(base + "/items/" + approvedOne + "/use",
				Map.of("mode", "required", "groupId", otherGroup)))).isEqualTo(400);
		assertThat(status(team.han().post(base + "/items/" + approvedOne + "/use", Map.of("mode", "sometimes"))))
			.isEqualTo(400);
		assertThat(status(team.han().post(base + "/items/" + waiting + "/use", Map.of("mode", "optional"))))
			.isEqualTo(409);
		assertThat(status(team.han().post(base + "/groups", Map.of("label", "우리 묶음", "pick", "one")))).isEqualTo(409);
		assertThat(status(team.han().post(base + "/groups", Map.of("label", "규칙 없는 묶음", "pick", "all"))))
			.isEqualTo(400);
		assertThat(status(team.han().post(base + "/items/" + approvedOne + "/pick", Map.of("picked", true))))
			.isEqualTo(409);
	}

	private static void await(CyclicBarrier start) {
		try {
			start.await();
		}
		catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	private void pickTogether(CyclicBarrier start, long item) {
		await(start);
		this.choices.pick("c5", "kim", item, true, SettingChoiceService.VIA_AGENT);
	}

	@Test
	void 새_버전_알림은_필수와_내가_고른_선택_세팅에만_붙는다() throws Exception {
		String session = project("c3");
		long required = approved("c3", session, "필수 알림 스킬", "출처: https://github.com/acme/req\n버전: 0.6.0", "backend");
		long mine = approved("c3", session, "고른 알림 스킬", "출처: https://github.com/acme/mine\n버전: 0.6.0", "backend");
		long other = approved("c3", session, "안 고른 알림 스킬", "출처: https://github.com/acme/other\n버전: 0.6.0",
				"backend");
		optional("c3", mine, null);
		optional("c3", other, null);
		assertThat(pick("c3", session, mine, true).isError()).isFalse();

		this.watch.refresh((owner, repo) -> new RemoteRelease("v0.7.0", NOTES));

		String text = list("c3", session, "backend");
		assertThat(section(text, "세팅(#" + required + ")")).contains("새 버전 있음: 0.6.0 → 0.7.0");
		assertThat(section(text, "세팅(#" + mine + ")")).contains("새 버전 있음: 0.6.0 → 0.7.0");
		assertThat(text.split("새 버전 있음", -1)).hasSize(3);
		assertThat(this.mcp.callTool("c3", KIM, session, "brief", Map.of("role", "backend")).text())
			.contains("세팅 새 버전 2건. list_settings로 본다.");

		assertThat(pick("c3", session, mine, false).isError()).isFalse();
		assertThat(this.mcp.callTool("c3", KIM, session, "brief", Map.of("role", "backend")).text())
			.contains("세팅 새 버전 1건.");
	}

	@Test
	void 화면의_새_버전_표시도_필수와_내가_고른_선택_세팅에만_붙는다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "cver");
		long required = pinned(team, "cver", "화면 필수 스킬", "req");
		long mine = pinned(team, "cver", "화면 고른 스킬", "mine");
		long other = pinned(team, "cver", "화면 안 고른 스킬", "other");
		approveOnScreen(team, "cver", required, Map.of("mode", "required"));
		approveOnScreen(team, "cver", mine, Map.of("mode", "optional"));
		approveOnScreen(team, "cver", other, Map.of("mode", "optional"));
		ok(team.kim().post("/api/projects/cver/setting-choices/items/" + mine + "/pick", Map.of("picked", true)));
		this.watch.refresh((owner, repo) -> new RemoteRelease("v0.7.0", NOTES));

		assertThat(versionIds(team.kim())).containsExactlyInAnyOrder(required, mine);
		assertThat(versionIds(team.han())).containsExactly(required);
	}

	private long pinned(TestTeam team, String project, String title, String repo) throws Exception {
		Map<String, Object> body = new HashMap<>();
		body.put("kind", "setting");
		body.put("title", title);
		body.put("summary", "새 버전을 보는 세팅.");
		body.put("body", "출처: https://github.com/acme/" + repo + "\n버전: 0.6.0");
		body.put("roles", List.of("common"));
		return ok(team.kim().post("/api/projects/" + project + "/items", body)).get("id").asLong();
	}

	private List<Long> versionIds(Browser browser) throws Exception {
		List<Long> found = new ArrayList<>();
		ok(browser.get("/api/projects/cver/setting-versions")).get("items")
			.forEach(node -> found.add(node.get("itemId").asLong()));
		return found;
	}

	@Test
	void 바꾸는_제안을_승인하면_선택과_묶음과_고른_사람을_이어받는다() throws Exception {
		String session = project("c4");
		long old = approved("c4", session, "옛 판 스킬", "출처: 옛 판", "backend");
		long group = group("c4", "판 묶음", "one");
		optional("c4", old, group);
		assertThat(pick("c4", session, old, true).isError()).isFalse();

		Map<String, Object> arguments = TestItems.item("새 판 스킬", "setting", "시험용 요약.", "backend");
		arguments.put("body", "출처: 새 판");
		arguments.put("replaces", old);
		long fresh = TestItems.added(this.mcp.callTool("c4", KIM, session, "add_item", arguments));
		this.approvals.approve("c4", fresh, new ReviewApproveRequest(updatedAt(fresh), null), "lead");

		assertThat(this.jdbc.queryForMap("SELECT mode, group_id FROM setting_options WHERE item_id=?", fresh))
			.containsEntry("mode", "optional").containsEntry("group_id", group);
		assertThat(picked("c4", "kim")).contains(fresh);
		assertThat(list("c4", session, "backend")).contains("내가 고른 선택 세팅 1건.").contains("세팅(#" + fresh + ") | 새 판 스킬")
			.doesNotContain("옛 판 스킬");

		long next = setting("c4", session, "필수로 올릴 스킬", "출처: 필수", "backend");
		this.approvals.approve("c4", next, new ReviewApproveRequest(updatedAt(next), new SettingUseRequest("required", null)),
				"lead");
		assertThat(this.jdbc.queryForObject("SELECT mode FROM setting_options WHERE item_id=?", String.class, next))
			.isEqualTo("required");
		assertThat(list("c4", session, "backend")).contains("필수 세팅 1건.").contains("세팅(#" + next + ")");
	}

	@Test
	void 화면에서_승인하며_선택과_묶음을_정하고_팀원이_고르면_승인자만_누가_골랐는지_본다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "chttp");
		String base = "/api/projects/chttp/setting-choices";
		JsonNode groups = ok(team.han().post(base + "/groups", Map.of("label", "화면 다듬기", "pick", "many")));
		long group = groups.get("groups").get(0).get("id").asLong();
		long first = proposed(team, "chttp", "첫 화면 스킬");
		long second = proposed(team, "chttp", "둘째 화면 스킬");
		approveOnScreen(team, "chttp", first, Map.of("mode", "optional", "groupId", group));
		approveOnScreen(team, "chttp", second, Map.of("mode", "optional", "groupId", group));

		JsonNode kimView = ok(team.kim().get(base));
		assertThat(kimView.get("canManage").asBoolean()).isFalse();
		assertThat(kimView.get("options")).hasSize(2);
		assertThat(kimView.get("mine")).isEmpty();

		ok(team.kim().post(base + "/items/" + first + "/pick", Map.of("picked", true)));
		JsonNode mine = ok(team.kim().post(base + "/items/" + second + "/pick", Map.of("picked", true)));
		assertThat(ids(mine.get("mine"))).containsExactly(first, second);
		assertThat(mine.get("picks")).isEmpty();

		JsonNode hanView = ok(team.han().get(base));
		assertThat(hanView.get("canManage").asBoolean()).isTrue();
		assertThat(hanView.get("picks")).hasSize(2);
		assertThat(hanView.get("picks").get(0).get("person").asString()).isEqualTo("kim");

		ok(team.han().patch(base + "/groups/" + group, Map.of("label", "화면 다듬기", "pick", "one")));
		assertThat(ids(ok(team.kim().get(base)).get("mine"))).containsExactly(second);

		assertThat(status(team.kim().post(base + "/items/" + first + "/use", Map.of("mode", "required")))).isEqualTo(403);
		assertThat(status(team.kim().post(base + "/groups", Map.of("label", "몰래", "pick", "one")))).isEqualTo(403);
		assertThat(status(team.kim().patch(base + "/groups/" + group, Map.of("label", "몰래", "pick", "many")))).isEqualTo(403);
		assertThat(ok(team.kim().get(base)).get("groups").get(0).get("label").asString()).isEqualTo("화면 다듬기");
		ok(team.han().post(base + "/items/" + second + "/use", Map.of("mode", "required")));
		assertThat(ok(team.kim().get(base)).get("mine")).isEmpty();
		assertThat(status(team.kim().post(base + "/items/" + second + "/pick", Map.of("picked", true)))).isEqualTo(409);

		Browser outsider = TestTeam.signedIn(this.port, "nobody@garlic.test");
		assertThat(status(outsider.get(base))).isEqualTo(404);
	}

	private long proposed(TestTeam team, String project, String title) throws Exception {
		Map<String, Object> body = new HashMap<>();
		body.put("kind", "setting");
		body.put("title", title);
		body.put("summary", "화면에서 고르는 세팅.");
		body.put("body", "출처: 화면");
		body.put("roles", List.of("common"));
		return ok(team.kim().post("/api/projects/" + project + "/items", body)).get("id").asLong();
	}

	private void approveOnScreen(TestTeam team, String project, long id, Map<String, Object> setting) throws Exception {
		JsonNode detail = ok(team.han().get("/api/projects/" + project + "/items/" + id));
		ok(team.han().post("/api/projects/" + project + "/items/" + id + "/approve",
				Map.of("updatedAt", detail.get("updatedAt").asLong(), "setting", setting)));
	}

	private static List<Long> ids(JsonNode array) {
		List<Long> found = new ArrayList<>();
		array.forEach(node -> found.add(node.asLong()));
		return found;
	}

	private static String section(String text, String start) {
		int from = text.indexOf(start);
		int end = text.indexOf("\n\n", from);
		return end < 0 ? text.substring(from) : text.substring(from, end);
	}

	private String project(String key) throws Exception {
		if (this.jdbc.queryForObject("SELECT count(*) FROM projects WHERE `key` = ?", Long.class, key) == 0) {
			TestDb.newProject(this.dataSource, key, "시험 프로젝트 " + key);
		}
		return this.mcp.openSession(key, KIM);
	}

	private long setting(String project, String session, String title, String body, String role) throws Exception {
		Map<String, Object> arguments = TestItems.item(title, "setting", "시험용 요약.", role);
		arguments.put("body", body);
		return TestItems.added(this.mcp.callTool(project, KIM, session, "add_item", arguments));
	}

	private long approved(String project, String session, String title, String body, String role) throws Exception {
		long id = setting(project, session, title, body, role);
		TestItems.approve(this.jdbc, id, "lead");
		return id;
	}

	private long group(String project, String label, String pick) {
		this.jdbc.update("INSERT INTO setting_groups(project, label, pick, created_by, created_at, updated_by, updated_at) "
				+ "VALUES (?,?,?,'lead',1,'lead',1)", project, label, pick);
		return this.jdbc.queryForObject("SELECT id FROM setting_groups WHERE project=? AND label=?", Long.class, project,
				label);
	}

	private void optional(String project, long item, Long group) {
		this.jdbc.update("INSERT INTO setting_options(item_id, project, mode, group_id, updated_by, updated_at) "
				+ "VALUES (?,?,'optional',?,'lead',1)", item, project, group);
	}

	private List<Long> picked(String project, String person) {
		return this.jdbc.queryForList("SELECT item_id FROM setting_picks WHERE project=? AND person=? AND picked=1 "
				+ "ORDER BY item_id", Long.class, project, person);
	}

	private long updatedAt(long id) {
		return this.jdbc.queryForObject("SELECT updated_at FROM items WHERE id=?", Long.class, id);
	}

	private ToolResult pick(String project, String session, long id, boolean picked) throws Exception {
		return this.mcp.callTool(project, KIM, session, "pick_setting", Map.of("id", id, "picked", picked));
	}

	private String list(String project, String session, String role) throws Exception {
		ToolResult result = this.mcp.callTool(project, KIM, session, "list_settings", Map.of("role", role));
		assertThat(result.isError()).as(result.text()).isFalse();
		return result.text();
	}

	private JsonNode ok(HttpResponse<String> response) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return new Browser(this.port).json(response);
	}

	private static int status(HttpResponse<String> response) {
		return response.statusCode();
	}

}
