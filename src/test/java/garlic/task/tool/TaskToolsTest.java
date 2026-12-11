package garlic.task.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import garlic.McpTestClient.ToolResult;
import garlic.McpTestClient;
import garlic.TestDb;
import garlic.TestItems;
import garlic.task.repository.TaskRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = "garlic.tokens=kim:test-token-kim:game|demo,lee:test-token-lee:game")
class TaskToolsTest {

	private static final String KIM = "test-token-kim";

	private static final String LEE = "test-token-lee";

	private static final Pattern CLAIM = Pattern.compile("#(\\d+)");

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

	@MockitoSpyBean
	private TaskRepository tasks;

	private McpTestClient mcp;

	private String kim;

	private String lee;

	@BeforeEach
	void 프로젝트와_사람을_만든다() throws Exception {
		TestItems.twoProjects(this.jdbc, this.dataSource);
		person("kim", "owner");
		person("lee", "member");
		this.mcp = new McpTestClient(this.port);
		this.kim = this.mcp.openSession("game", KIM);
		this.lee = this.mcp.openSession("game", LEE);
	}

	@Test
	void 내가_맡은_일에_표시를_걸면_이어진다() throws Exception {
		long task = task("game", "검색 API", "kim");

		ToolResult result = claim(KIM, this.kim, "feat/k1", "k1/server/search", task);

		assertThat(result.isError()).as(result.text()).isFalse();
		assertThat(result.text()).contains("- 할 일: #" + task + " 검색 API");
		long id = claimed(result);
		assertThat(this.jdbc.queryForObject("SELECT task_id FROM work_claims WHERE id = ?", Long.class, id)).isEqualTo(task);
	}

	@Test
	void 남이_맡은_일과_아무도_맡지_않은_일과_끝난_일은_거절한다() throws Exception {
		long leeTask = task("game", "결제", "lee");
		long free = task("game", "아무도", null);
		long closed = task("game", "끝난 일", "kim");
		long now = System.currentTimeMillis() + 10;
		this.jdbc.update("UPDATE tasks SET status='done', closed_by='kim', closed_at=?, updated_by='kim', updated_at=? "
				+ "WHERE id=?", now, now, closed);
		long otherProject = task("demo", "다른 프로젝트", null);

		assertThat(claim(KIM, this.kim, "feat/k2", "k2/a/b", leeTask).text())
			.startsWith("거절: 내 주인(kim)이 맡은 할 일이 아니다(#" + leeTask + ", 담당 lee).")
			.contains("가져가기를 누른 뒤");
		assertThat(claim(KIM, this.kim, "feat/k2", "k2/a/b", free).text()).contains("아무도 맡지 않음");
		assertThat(claim(KIM, this.kim, "feat/k2", "k2/a/b", closed).text())
			.startsWith("거절: 이미 끝났거나 취소한 할 일이다(#" + closed + ").");
		assertThat(claim(KIM, this.kim, "feat/k2", "k2/a/b", otherProject).text())
			.startsWith("거절: 이 프로젝트에 없는 할 일 번호다(#" + otherProject + ").");
		assertThat(claim(KIM, this.kim, "feat/k2", "k2/a/b", 999_999L).text()).startsWith("거절: 이 프로젝트에 없는 할 일 번호다");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM work_claims WHERE branch = 'feat/k2'", Long.class)).isZero();
	}

	@Test
	void 할_일_없이_건_표시에_나중에_잇고_다른_일로는_바꾸지_못한다() throws Exception {
		long first = task("game", "첫째", "kim");
		long second = task("game", "둘째", "kim");

		long id = claimed(claim(KIM, this.kim, "feat/k3", "k3/a/b", null));
		assertThat(this.jdbc.queryForObject("SELECT task_id FROM work_claims WHERE id = ?", Long.class, id)).isNull();

		ToolResult linked = claim(KIM, this.kim, "feat/k3", "k3/a/c", first);
		assertThat(linked.text()).contains("- 할 일: #" + first + " 첫째");
		assertThat(this.jdbc.queryForObject("SELECT task_id FROM work_claims WHERE id = ?", Long.class, id)).isEqualTo(first);

		ToolResult other = claim(KIM, this.kim, "feat/k3", "k3/a/d", second);
		assertThat(other.text()).startsWith("거절: 이 브랜치의 표시(#" + id + ")는 이미 다른 할 일(#" + first + ")에 이어져 있다.");
		assertThat(this.jdbc.queryForList("SELECT path FROM work_claim_areas WHERE claim_id = ?", String.class, id))
			.containsExactlyInAnyOrder("k3/a/b", "k3/a/c");
	}

	@Test
	void log_work의_task_id는_기록을_붙이기만_하고_할_일을_끝내지_않는다() throws Exception {
		long task = task("game", "기록 붙이기", "lee");
		Map<String, Object> arguments = new HashMap<>();
		arguments.put("agent_role", "backend");
		arguments.put("summary", "검색을 만들었다");
		arguments.put("changed", "검색 주소");
		arguments.put("task_id", task);

		ToolResult result = this.mcp.callTool("game", LEE, this.lee, "log_work", arguments);

		assertThat(result.isError()).as(result.text()).isFalse();
		assertThat(result.text()).contains("할 일(#" + task + ")에 붙였다").contains("끝내기를 눌러 달라고");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM work_logs WHERE task_id = ?", Long.class, task)).isOne();
		assertThat(this.jdbc.queryForObject("SELECT status FROM tasks WHERE id = ?", String.class, task)).isEqualTo("taken");

		arguments.put("task_id", task("demo", "남의 프로젝트", null));
		assertThat(this.mcp.callTool("game", LEE, this.lee, "log_work", arguments).text())
			.startsWith("거절: 이 프로젝트에 없는 할 일 번호다");
	}

	@Test
	void log_work에_task_id와_pr을_같이_적으면_기록이_PR을_잇는다() throws Exception {
		long task = task("game", "PR 잇기", "lee");
		Map<String, Object> arguments = new HashMap<>();
		arguments.put("agent_role", "backend");
		arguments.put("summary", "검색을 만들었다");
		arguments.put("changed", "검색 주소");
		arguments.put("task_id", task);
		arguments.put("pr", "57");

		ToolResult result = this.mcp.callTool("game", LEE, this.lee, "log_work", arguments);

		assertThat(result.isError()).as(result.text()).isFalse();
		assertThat(result.text()).contains("할 일(#" + task + ")에 붙였다").contains("끝내기를 눌러 달라고");
		assertThat(this.jdbc.queryForObject("SELECT pr FROM work_logs WHERE task_id = ?", String.class, task)).isEqualTo("57");
		assertThat(this.jdbc.queryForObject("SELECT status FROM tasks WHERE id = ?", String.class, task)).isEqualTo("taken");
	}

	@Test
	void log_work는_남이_맡았거나_끝난_할_일에_붙지_않는다() throws Exception {
		long others = task("game", "kim의 일", "kim");
		long open = task("game", "열린 일", null);
		long closed = task("game", "끝난 일", "lee");
		this.jdbc.update("UPDATE tasks SET status='done', closed_by='lee', closed_at=updated_at+1, updated_by='lee', "
				+ "updated_at=updated_at+1 WHERE id=?", closed);
		Map<String, Object> arguments = new HashMap<>();
		arguments.put("agent_role", "backend");
		arguments.put("summary", "검색을 만들었다");
		arguments.put("changed", "검색 주소");
		arguments.put("pr", "58");

		arguments.put("task_id", others);
		assertThat(this.mcp.callTool("game", LEE, this.lee, "log_work", arguments).text())
			.startsWith("거절: 내 주인(lee)이 맡은 할 일이 아니다(#" + others + ", 담당 kim).");
		arguments.put("task_id", open);
		assertThat(this.mcp.callTool("game", LEE, this.lee, "log_work", arguments).text())
			.startsWith("거절: 내 주인(lee)이 맡은 할 일이 아니다(#" + open + ", 아무도 맡지 않음).");
		arguments.put("task_id", closed);
		assertThat(this.mcp.callTool("game", LEE, this.lee, "log_work", arguments).text())
			.startsWith("거절: 이미 끝났거나 취소한 할 일이다(#" + closed + ").");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM work_logs WHERE pr = '58'", Long.class)).isZero();
	}

	@Test
	void 만료로_풀린_일에_기록하면_다시_가져오라고_알린다() throws Exception {
		long released = task("game", "풀린 일", "lee");
		this.jdbc.update("UPDATE tasks SET status='open', assignee=NULL, taken_at=NULL, taken_tool=NULL, updated_by='만료', "
				+ "updated_at=updated_at+1 WHERE id=?", released);
		Map<String, Object> arguments = new HashMap<>();
		arguments.put("agent_role", "backend");
		arguments.put("summary", "이어서 했다");
		arguments.put("changed", "검색 주소");
		arguments.put("task_id", released);
		assertThat(this.mcp.callTool("game", LEE, this.lee, "log_work", arguments).text())
			.startsWith("거절: 맡은 뒤 24시간 동안 작업 기록도 작업 중 표시도 없어서 서버가 맡음을 풀었다(#" + released + ").")
			.contains("take_task로 다시 가져온 뒤");
	}

	@Test
	void brief_맨_앞에_내가_맡은_일만_나온다() throws Exception {
		long mine = task("game", "내 일", "lee");
		this.jdbc.update("UPDATE tasks SET start_on = '2026-11-28' WHERE id = ?", mine);
		task("game", "kim의 일", "kim");
		task("game", "열린 일", null);

		ToolResult result = this.mcp.callTool("game", LEE, this.lee, "brief", Map.of("role", "qa"));

		String text = result.text();
		int start = text.indexOf("## 내가 맡은 일 (1건)");
		assertThat(start).isPositive().isLessThan(text.indexOf("## 넘겨받은 작업"));
		String section = text.substring(start, text.indexOf("\n## ", start + 1));
		assertThat(section).contains("할 일(#" + mine + ") | 내 일 | 파트: backend | 시작: 2026-11-28 | 마감: 2026-12-01")
			.contains("claim_area와 log_work의 task_id")
			.doesNotContain("kim의 일")
			.doesNotContain("열린 일");
	}

	@Test
	void 주인과_승인자의_에이전트만_할_일을_만들고_파트를_꼭_정한다() throws Exception {
		ToolResult made = this.mcp.callTool("game", KIM, this.kim, "create_task",
				Map.of("agent_role", "planning", "title", "결제 API 만들기", "role", "backend", "start_on", "2026-12-02",
						"due_on", "2026-12-05"));
		assertThat(made.isError()).as(made.text()).isFalse();
		assertThat(made.text()).startsWith("만든 할 일: #").contains("파트 backend에 맡겼다").contains("- 시작: 2026-12-02\n- 마감: 2026-12-05");
		long id = claimed(made);
		Map<String, Object> row = this.jdbc.queryForMap("SELECT * FROM tasks WHERE id = ?", id);
		assertThat(row).containsEntry("created_by", "kim")
			.containsEntry("created_via", "agent")
			.containsEntry("role", "backend")
			.containsEntry("status", "open");
		assertThat(row.get("assignee")).isNull();
		assertThat(row.get("start_on")).hasToString("2026-12-02");
		assertThat(row.get("due_on")).hasToString("2026-12-05");

		ToolResult member = this.mcp.callTool("game", LEE, this.lee, "create_task",
				Map.of("agent_role", "backend", "title", "팀원이 만든 일", "role", "backend"));
		assertThat(member.text()).startsWith("거절: 내 주인(lee)은 이 프로젝트의 주인이나 승인자가 아니라서 할 일을 만들지 못한다.");
		assertThat(this.mcp.callTool("game", KIM, this.kim, "create_task",
				Map.of("agent_role", "planning", "title", "x", "role", "lead")).text()).startsWith("거절: 이 프로젝트에 없는 역할이에요(lead).");
		assertThat(this.mcp.callTool("game", KIM, this.kim, "create_task",
				Map.of("agent_role", "planning", "title", "x", "role", "backend", "due_on", "다음 주")).text())
			.startsWith("거절: 마감 날짜를 읽지 못했다");
		assertThat(this.mcp.callTool("game", KIM, this.kim, "create_task",
				Map.of("agent_role", "planning", "title", "x", "role", "backend", "start_on", "내일")).text())
			.startsWith("거절: 시작 날짜를 읽지 못했다");
		assertThat(this.mcp.callTool("game", KIM, this.kim, "create_task",
				Map.of("agent_role", "planning", "title", "x", "role", "backend", "due_on", "+10000-01-01")).text())
			.startsWith("거절: 마감 날짜를 읽지 못했다");
		assertThat(this.mcp.callTool("game", KIM, this.kim, "create_task",
				Map.of("agent_role", "planning", "title", "x", "role", "backend", "start_on", "2026-12-09", "due_on", "2026-12-08"))
			.text()).startsWith("거절: 시작일(2026-12-09)이 마감(2026-12-08)보다 늦다.");
		assertThat(this.mcp.callTool("game", KIM, this.kim, "create_task",
				Map.of("agent_role", "planning", "title", "x", "role", "backend", "body",
						"garlic_m_abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG")).text()).startsWith("거절: ");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM tasks WHERE title IN ('팀원이 만든 일', 'x')", Long.class))
			.isZero();
	}

	@Test
	void 에이전트는_자기_파트의_열린_일만_가져가고_담당은_토큰의_주인이다() throws Exception {
		long backend = task("game", "가져갈 백엔드 일", null);
		long frontend = task("game", "프론트 일", null);
		this.jdbc.update("UPDATE tasks SET role = 'frontend' WHERE id = ?", frontend);
		long noRole = task("game", "파트 없는 일", null);
		this.jdbc.update("UPDATE tasks SET role = NULL WHERE id = ?", noRole);
		long kimTask = task("game", "kim이 맡은 일", "kim");
		long closed = task("game", "끝난 백엔드 일", null);
		long now = System.currentTimeMillis() + 10;
		this.jdbc.update("UPDATE tasks SET status='dropped', closed_by='kim', closed_at=?, updated_by='kim', updated_at=? "
				+ "WHERE id=?", now, now, closed);

		ToolResult taken = take(LEE, this.lee, "backend", backend);
		assertThat(taken.isError()).as(taken.text()).isFalse();
		assertThat(taken.text()).startsWith("가져갔다: 할 일(#" + backend + ") 가져갈 백엔드 일. 담당은 내 주인(lee)이다.");
		assertThat(this.jdbc.queryForMap("SELECT status, assignee FROM tasks WHERE id = ?", backend))
			.containsEntry("status", "taken").containsEntry("assignee", "lee");
		assertThat(take(LEE, this.lee, "backend", backend).text()).startsWith("이미 내 주인(lee)이 맡은 일이다");

		assertThat(take(LEE, this.lee, "backend", frontend).text())
			.startsWith("거절: 다른 파트(frontend)의 할 일이다(#" + frontend + ").");
		assertThat(take(LEE, this.lee, "backend", noRole).text()).startsWith("거절: 파트를 정하지 않은 할 일이다");
		assertThat(take(LEE, this.lee, "backend", kimTask).text())
			.startsWith("거절: 이미 다른 사람이 맡은 일이다(#" + kimTask + ", 담당 kim).");
		assertThat(take(LEE, this.lee, "backend", closed).text()).startsWith("거절: 이미 끝났거나 취소한 할 일이다");
		assertThat(take(LEE, this.lee, "backend", 999_999L).text()).startsWith("거절: 이 프로젝트에 없는 할 일 번호다");
		assertThat(this.jdbc.queryForList("SELECT status FROM tasks WHERE id IN (?, ?, ?)", String.class, frontend, noRole,
				closed)).containsExactlyInAnyOrder("open", "open", "dropped");
		assertThat(claim(LEE, this.lee, "feat/k6", "k6/a/b", backend).text()).contains("- 할 일: #" + backend);
	}

	@Test
	void 같은_주인의_에이전트가_동시에_가져가면_늦은_쪽도_성공으로_답한다() throws Exception {
		long backend = task("game", "동시에 가져갈 일", null);
		// 이 도구가 읽은 뒤 쓰기 전에 같은 주인의 다른 호출이 먼저 가져간 것처럼 만든다.
		doAnswer(call -> {
			call.callRealMethod();
			return call.callRealMethod();
		}).when(this.tasks).take(eq("game"), eq(backend), eq("lee"), anyString(), anyLong(), anyLong());

		ToolResult taken = take(LEE, this.lee, "backend", backend);

		assertThat(taken.isError()).as(taken.text()).isFalse();
		assertThat(taken.text()).startsWith("이미 내 주인(lee)이 맡은 일이다: 할 일(#" + backend + ")");
		assertThat(this.jdbc.queryForMap("SELECT status, assignee FROM tasks WHERE id = ?", backend))
			.containsEntry("status", "taken").containsEntry("assignee", "lee");
		// 다른 시험의 "내가 맡은 일" 수에 끼지 않게 끝내 둔다.
		long later = System.currentTimeMillis() + 10;
		this.jdbc.update("UPDATE tasks SET status='done', closed_by='lee', closed_at=?, updated_by='lee', updated_at=? "
				+ "WHERE id=?", later, later, backend);
	}

	@Test
	void brief에_내_파트의_열린_일이_나온다() throws Exception {
		long open = task("game", "brief에 보일 qa 일", null);
		this.jdbc.update("UPDATE tasks SET role = 'qa', start_on = '2026-11-30' WHERE id = ?", open);
		long other = task("game", "brief에 안 보일 백엔드 일", null);
		long takenQa = task("game", "맡은 qa 일", "kim");
		this.jdbc.update("UPDATE tasks SET role = 'qa' WHERE id = ?", takenQa);

		String text = this.mcp.callTool("game", LEE, this.lee, "brief", Map.of("role", "qa")).text();
		int start = text.indexOf("## 내 파트의 열린 일");
		assertThat(start).isGreaterThan(text.indexOf("## 내가 맡은 일")).isLessThan(text.indexOf("## 넘겨받은 작업"));
		String section = text.substring(start, text.indexOf("\n## ", start + 1));
		assertThat(section).contains("할 일(#" + open + ") | brief에 보일 qa 일 | 시작: 2026-11-30 | 마감: 2026-12-01")
			.contains("take_task")
			.doesNotContain("#" + other + " ")
			.doesNotContain("맡은 qa 일");
	}

	@Test
	void 두_도구의_입력값() throws Exception {
		Map<String, tools.jackson.databind.JsonNode> tools = new HashMap<>();
		for (tools.jackson.databind.JsonNode tool : this.mcp.listTools("game", KIM, this.kim)) {
			tools.put(tool.get("name").asString(), tool);
		}
		assertThat(tools.get("create_task").get("inputSchema").get("properties").propertyNames())
			.containsExactlyInAnyOrder("agent_role", "title", "role", "body", "start_on", "due_on");
		assertThat(tools.get("create_task").get("inputSchema").get("required")).hasSize(3);
		assertThat(tools.get("take_task").get("inputSchema").get("properties").propertyNames())
			.containsExactlyInAnyOrder("agent_role", "task_id");
		assertThat(tools.get("take_task").get("annotations").get("readOnlyHint").asBoolean()).isFalse();
	}

	private ToolResult take(String token, String session, String role, long taskId) throws Exception {
		return this.mcp.callTool("game", token, session, "take_task", Map.of("agent_role", role, "task_id", taskId));
	}

	private void person(String name, String role) {
		if (this.jdbc.queryForObject("SELECT count(*) FROM project_people WHERE project = 'game' AND name = ?", Long.class,
				name) > 0) {
			return;
		}
		long now = System.currentTimeMillis();
		this.jdbc.update("INSERT INTO users(email,name,created_at,updated_at) VALUES (?,?,?,?)", name + "@garlic.test", name,
				now, now);
		long user = this.jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, name + "@garlic.test");
		this.jdbc.update("UPDATE members SET user_id = ? WHERE project = 'game' AND name = ? AND user_id IS NULL", user, name);
		this.jdbc.update("INSERT INTO project_people(project,user_id,name,role,created_by,created_at,updated_by,updated_at) "
				+ "VALUES ('game',?,?,?,'test',?,'test',?)", user, name, role, now, now);
	}

	private long task(String project, String title, String assignee) {
		long now = System.currentTimeMillis();
		this.jdbc.update("INSERT INTO tasks(project,title,role,due_on,created_by,created_via,created_at,updated_by,updated_at) "
				+ "VALUES (?,?,'backend','2026-12-01','kim','human',?,'kim',?)", project, title, now, now);
		long id = this.jdbc.queryForObject("SELECT max(id) FROM tasks", Long.class);
		if (assignee != null) {
			this.jdbc.update("UPDATE tasks SET status='taken', assignee=?, taken_at=?, updated_by=?, updated_at=? WHERE id=?",
					assignee, now + 1, assignee, now + 1, id);
		}
		return id;
	}

	private ToolResult claim(String token, String session, String branch, String area, Long taskId) throws Exception {
		Map<String, Object> arguments = new HashMap<>();
		arguments.put("agent_role", "backend");
		arguments.put("branch", branch);
		arguments.put("summary", "할 일 잇기 시험");
		arguments.put("areas", List.of(area));
		if (taskId != null) {
			arguments.put("task_id", taskId);
		}
		return this.mcp.callTool("game", token, session, "claim_area", arguments);
	}

	private static long claimed(ToolResult result) {
		assertThat(result.isError()).as(result.text()).isFalse();
		Matcher matcher = CLAIM.matcher(result.text());
		assertThat(matcher.find()).as(result.text()).isTrue();
		return Long.parseLong(matcher.group(1));
	}

}
