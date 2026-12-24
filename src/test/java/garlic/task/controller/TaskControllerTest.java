package garlic.task.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.Map;

import garlic.TestDb;
import garlic.login.controller.Browser;
import garlic.login.service.SessionService;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = { "garlic.login.fake=true", "garlic.auth.limit.max-failures=0" })
class TaskControllerTest {

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	private record Team(Browser boss, Browser kim, Browser lee, Browser han) {
	}

	@Test
	void 만들고_가져가고_끝낸다() throws Exception {
		Team team = team("tasks1");

		JsonNode made = ok(team.kim().post("/api/projects/tasks1/tasks",
				Map.of("title", "  로그인 화면  ", "body", "구글 단추", "role", "frontend", "dueOn", "2026-12-01")));
		long id = made.get("id").asLong();
		assertThat(made.get("title").asString()).isEqualTo("로그인 화면");
		assertThat(made.get("status").asString()).isEqualTo("open");
		assertThat(made.get("createdBy").asString()).isEqualTo("kim");
		assertThat(made.get("createdVia").asString()).isEqualTo("human");
		assertThat(made.get("dueOn").asString()).isEqualTo("2026-12-01");
		assertThat(made.get("assignee").isNull()).isTrue();

		JsonNode taken = ok(team.lee().post(path("tasks1", id, "take"), at(made)));
		assertThat(taken.get("status").asString()).isEqualTo("taken");
		assertThat(taken.get("assignee").asString()).isEqualTo("lee");

		JsonNode list = ok(team.lee().get("/api/projects/tasks1/tasks"));
		assertThat(list.get("me").asString()).isEqualTo("lee");
		assertThat(list.get("canManage").asBoolean()).isFalse();
		assertThat(list.get("tasks")).hasSize(1);

		JsonNode done = ok(team.lee().post(path("tasks1", id, "done"), at(taken)));
		assertThat(done.get("status").asString()).isEqualTo("done");
		assertThat(done.get("closedBy").asString()).isEqualTo("lee");
		assertThat(ok(team.lee().get("/api/projects/tasks1/tasks")).get("tasks")).isEmpty();
		assertThat(ok(team.lee().get("/api/projects/tasks1/tasks?status=done")).get("tasks")).hasSize(1);
		assertThat(this.jdbc.queryForList("SELECT `change` FROM task_history WHERE task_id = ? ORDER BY id", String.class, id))
			.containsExactly("create", "take", "done");
	}

	@Test
	void 남이_맡은_일은_못_가져가고_담당자나_주인_승인자만_내려놓는다() throws Exception {
		Team team = team("tasks2");
		JsonNode task = ok(team.kim().post("/api/projects/tasks2/tasks", Map.of("title", "결제")));
		long id = task.get("id").asLong();
		task = ok(team.kim().post(path("tasks2", id, "take"), at(task)));

		assertThat(error(team.lee().post(path("tasks2", id, "take"), at(task)), 409)).isEqualTo("taken");
		assertThat(error(team.lee().post(path("tasks2", id, "release"), at(task)), 403)).isEqualTo("not_yours");
		assertThat(error(team.lee().post(path("tasks2", id, "done"), at(task)), 403)).isEqualTo("not_yours");

		task = ok(team.han().post(path("tasks2", id, "release"), at(task)));
		assertThat(task.get("status").asString()).isEqualTo("open");
		task = ok(team.lee().post(path("tasks2", id, "take"), at(task)));
		assertThat(task.get("assignee").asString()).isEqualTo("lee");
		task = ok(team.kim().post(path("tasks2", id, "drop"), at(task)));
		assertThat(task.get("status").asString()).isEqualTo("dropped");
		assertThat(error(team.boss().post(path("tasks2", id, "take"), at(task)), 409)).isEqualTo("closed");
	}

	@Test
	void 읽은_뒤에_바뀌었으면_409로_거절한다() throws Exception {
		Team team = team("tasks3");
		JsonNode task = ok(team.kim().post("/api/projects/tasks3/tasks", Map.of("title", "충돌")));
		long id = task.get("id").asLong();
		ok(team.kim().post(path("tasks3", id, "take"), at(task)));

		assertThat(error(team.lee().post(path("tasks3", id, "take"), at(task)), 409)).isEqualTo("taken");
		JsonNode taken = ok(team.kim().get("/api/projects/tasks3/tasks")).get("tasks").get(0);
		assertThat(error(team.kim().post(path("tasks3", id, "release"), at(task)), 409)).isEqualTo("changed");
		ok(team.kim().post(path("tasks3", id, "release"), at(taken)));
		assertThat(error(team.kim().post(path("tasks3", id, "release"), Map.of()), 400)).isEqualTo("invalid");
	}

	@Test
	void 틀린_입력과_다른_프로젝트는_받지_않는다() throws Exception {
		Team team = team("tasks4");
		assertThat(error(team.kim().post("/api/projects/tasks4/tasks", Map.of("title", " ")), 400)).isEqualTo("invalid");
		assertThat(error(team.kim().post("/api/projects/tasks4/tasks", Map.of("title", "가".repeat(121))), 400))
			.isEqualTo("invalid");
		assertThat(error(team.kim().post("/api/projects/tasks4/tasks", Map.of("title", "x", "body", "가".repeat(4001))), 400))
			.isEqualTo("invalid");
		assertThat(error(team.kim().post("/api/projects/tasks4/tasks", Map.of("title", "x", "role", "lead")), 400))
			.isEqualTo("invalid");
		assertThat(error(team.kim().post("/api/projects/tasks4/tasks", Map.of("title", "x", "dueOn", "12월 1일")), 400))
			.isEqualTo("invalid");
		assertThat(error(team.kim().post("/api/projects/tasks4/tasks",
				Map.of("title", "x", "body", "garlic_m_abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG")), 400)).isEqualTo("secret");
		assertThat(error(team.kim().get("/api/projects/tasks4/tasks?status=doing"), 400)).isEqualTo("invalid");

		Team other = team("tasks5");
		Browser stranger = join(other.boss(), "tasks5", "park@garlic.test", "member");
		assertThat(error(stranger.get("/api/projects/tasks4/tasks"), 404)).isEqualTo("not_found");
		JsonNode task = ok(team.kim().post("/api/projects/tasks4/tasks", Map.of("title", "남의 일")));
		assertThat(error(other.kim().post(path("tasks5", task.get("id").asLong(), "take"), at(task)), 404))
			.isEqualTo("not_found");
		assertThat(team.kim().postWith("/api/projects/tasks4/tasks", Map.of("title", "x"), team.kim().origin(), null)
			.statusCode()).isEqualTo(403);
	}

	@Test
	void 에이전트가_할_일_번호로_건_표시가_목록에_붙어_나온다() throws Exception {
		Team team = team("tasks6");
		JsonNode task = ok(team.kim().post("/api/projects/tasks6/tasks", Map.of("title", "검색")));
		long id = task.get("id").asLong();
		ok(team.kim().post(path("tasks6", id, "take"), at(task)));
		long now = System.currentTimeMillis();
		this.jdbc.update("INSERT INTO work_claims(project,author,agent_role,branch,summary,task_id,created_at,expires_at) "
				+ "VALUES ('tasks6','kim','backend','feat/search','검색',?,?,?)", id, now, now + 3_600_000L);
		long claim = this.jdbc.queryForObject("SELECT max(id) FROM work_claims", Long.class);
		this.jdbc.update("INSERT INTO work_claim_areas(claim_id, path) VALUES (?, 'src/search')", claim);
		this.jdbc.update("INSERT INTO work_logs(project,author,agent_role,summary,changed,task_id,created_at) "
				+ "VALUES ('tasks6','kim','backend','검색 주소','바꾼 것',?,?)", id, now);

		JsonNode shown = ok(team.lee().get("/api/projects/tasks6/tasks")).get("tasks").get(0);
		assertThat(shown.get("claims").get(0).get("branch").asString()).isEqualTo("feat/search");
		assertThat(shown.get("claims").get(0).get("areas").get(0).asString()).isEqualTo("src/search");
		assertThat(shown.get("logs").get(0).get("summary").asString()).isEqualTo("검색 주소");

		JsonNode overview = ok(team.kim().get("/api/projects/tasks6/overview"));
		assertThat(overview.get("claims").get(0).get("taskId").asLong()).isEqualTo(id);
		assertThat(overview.get("claims").get(0).get("taskTitle").asString()).isEqualTo("검색");
		assertThat(overview.get("myTasks").asInt()).isOne();
		assertThat(ok(team.lee().get("/api/projects/tasks6/overview")).get("myTasks").asInt()).isZero();
	}

	@Test
	void 도구_이름이_할_일과_메인_페이지에_실린다() throws Exception {
		Team team = team("tasks7");
		long now = System.currentTimeMillis();
		this.jdbc.update("INSERT INTO tasks(project,title,role,created_by,created_via,created_tool,created_at,updated_by,"
				+ "updated_at) VALUES ('tasks7','에이전트 일','backend','kim','agent','Gemini',?,'kim',?)", now, now);
		long id = this.jdbc.queryForObject("SELECT max(id) FROM tasks", Long.class);
		this.jdbc.update("UPDATE tasks SET status='taken', assignee='kim', taken_at=?, taken_tool='Codex', updated_by='kim', "
				+ "updated_at=? WHERE id=?", now + 1, now + 1, id);
		this.jdbc.update("INSERT INTO work_claims(project,author,agent_role,tool,branch,summary,task_id,created_at,expires_at) "
				+ "VALUES ('tasks7','kim','backend','Claude','feat/tool','도구',?,?,?)", id, now, now + 3_600_000L);
		long claim = this.jdbc.queryForObject("SELECT max(id) FROM work_claims", Long.class);
		this.jdbc.update("INSERT INTO work_claim_areas(claim_id, path) VALUES (?, 'src/tool')", claim);
		this.jdbc.update("INSERT INTO work_logs(project,author,agent_role,tool,summary,changed,task_id,created_at) "
				+ "VALUES ('tasks7','kim','frontend','Codex','도구 기록','바꾼 것',?,?)", id, now);
		JsonNode human = ok(team.lee().post("/api/projects/tasks7/tasks", Map.of("title", "사람 일")));
		ok(team.lee().post(path("tasks7", human.get("id").asLong(), "take"), at(human)));

		JsonNode list = ok(team.lee().get("/api/projects/tasks7/tasks")).get("tasks");
		JsonNode agent = list.get(0);
		assertThat(agent.get("createdTool").asString()).isEqualTo("Gemini");
		assertThat(agent.get("takenTool").asString()).isEqualTo("Codex");
		assertThat(agent.get("claims").get(0).get("tool").asString()).isEqualTo("Claude");
		assertThat(agent.get("logs").get(0).get("tool").asString()).isEqualTo("Codex");
		JsonNode byHand = list.get(1);
		assertThat(byHand.get("createdVia").asString()).isEqualTo("human");
		assertThat(byHand.get("createdTool").isNull()).isTrue();
		assertThat(byHand.get("takenTool").isNull()).isTrue();

		JsonNode overview = ok(team.kim().get("/api/projects/tasks7/overview"));
		assertThat(overview.get("claims").get(0).get("tool").asString()).isEqualTo("Claude");
		assertThat(overview.get("recent").get(0).get("tool").asString()).isEqualTo("Codex");
		assertThat(overview.get("recent").get(0).get("agentRole").asString()).isEqualTo("frontend");
	}

	@Test
	void 시작일과_마감을_적고_담당자_만든_사람_승인자가_고친다() throws Exception {
		Team team = team("tasks8");
		JsonNode task = ok(team.kim().post("/api/projects/tasks8/tasks",
				Map.of("title", "기간", "startOn", "2026-12-07", "dueOn", "2026-12-09")));
		long id = task.get("id").asLong();
		assertThat(task.get("startOn").asString()).isEqualTo("2026-12-07");
		assertThat(task.get("dueOn").asString()).isEqualTo("2026-12-09");
		assertThat(error(team.kim().post("/api/projects/tasks8/tasks",
				Map.of("title", "x", "startOn", "2026-12-10", "dueOn", "2026-12-09")), 400)).isEqualTo("invalid");
		assertThat(error(team.kim().post("/api/projects/tasks8/tasks", Map.of("title", "x", "startOn", "다음 주")), 400))
			.isEqualTo("invalid");
		assertThat(error(team.kim().post("/api/projects/tasks8/tasks", Map.of("title", "x", "startOn", "0999-12-31")), 400))
			.isEqualTo("invalid");
		assertThat(error(team.kim().post("/api/projects/tasks8/tasks", Map.of("title", "x", "dueOn", "+10000-01-01")), 400))
			.isEqualTo("invalid");

		assertThat(error(team.lee().post(path("tasks8", id, "dates"), dates(task, "2026-12-08", "2026-12-12")), 403))
			.isEqualTo("not_yours");
		assertThat(error(team.kim().post(path("tasks8", id, "dates"), dates(task, "2026-12-13", "2026-12-12")), 400))
			.isEqualTo("invalid");
		assertThat(error(team.kim().post(path("tasks8", id, "dates"), Map.of("dueOn", "2026-12-12")), 400)).isEqualTo("invalid");
		JsonNode moved = ok(team.kim().post(path("tasks8", id, "dates"), dates(task, "2026-12-08", "2026-12-12")));
		assertThat(moved.get("startOn").asString()).isEqualTo("2026-12-08");
		assertThat(moved.get("dueOn").asString()).isEqualTo("2026-12-12");
		assertThat(error(team.kim().post(path("tasks8", id, "dates"), dates(task, null, null)), 409)).isEqualTo("changed");

		moved = ok(team.lee().post(path("tasks8", id, "take"), at(moved)));
		moved = ok(team.lee().post(path("tasks8", id, "dates"), dates(moved, null, "2026-12-15")));
		assertThat(moved.get("startOn").isNull()).isTrue();
		assertThat(moved.get("dueOn").asString()).isEqualTo("2026-12-15");
		moved = ok(team.han().post(path("tasks8", id, "dates"), dates(moved, null, null)));
		assertThat(moved.get("dueOn").isNull()).isTrue();
		assertThat(moved.get("updatedAt").asLong()).isGreaterThan(task.get("updatedAt").asLong());

		moved = ok(team.lee().post(path("tasks8", id, "done"), at(moved)));
		assertThat(error(team.lee().post(path("tasks8", id, "dates"), dates(moved, null, "2026-12-20")), 409))
			.isEqualTo("closed");
		assertThat(this.jdbc.queryForList("SELECT `change` FROM task_history WHERE task_id = ? ORDER BY id", String.class, id))
			.containsExactly("create", "edit", "take", "edit", "edit", "done");
		assertThat(this.jdbc.queryForObject("SELECT JSON_UNQUOTE(JSON_EXTRACT(snapshot, '$.start_on')) FROM task_history "
				+ "WHERE task_id = ? ORDER BY id LIMIT 1 OFFSET 1", String.class, id)).isEqualTo("2026-12-08");
	}

	@Test
	void 담당자와_상태로_거르고_마감이_가까운_일부터_준다() throws Exception {
		Team team = team("tasks9");
		long late = ok(team.kim().post("/api/projects/tasks9/tasks", Map.of("title", "늦은 마감", "dueOn", "2026-12-20")))
			.get("id").asLong();
		JsonNode none = ok(team.kim().post("/api/projects/tasks9/tasks", Map.of("title", "마감 없음")));
		JsonNode soon = ok(team.kim().post("/api/projects/tasks9/tasks", Map.of("title", "가까운 마감", "dueOn", "2026-12-10")));
		JsonNode closed = ok(team.kim().post("/api/projects/tasks9/tasks", Map.of("title", "끝낸 일", "dueOn", "2026-12-01")));
		ok(team.lee().post(path("tasks9", soon.get("id").asLong(), "take"), at(soon)));
		JsonNode kims = ok(team.kim().post(path("tasks9", none.get("id").asLong(), "take"), at(none)));
		ok(team.kim().post(path("tasks9", closed.get("id").asLong(), "drop"), at(closed)));
		JsonNode later = ok(team.kim().post("/api/projects/tasks9/tasks", Map.of("title", "나중에 끝낸 일", "dueOn", "2026-11-01")));
		ok(team.kim().post(path("tasks9", later.get("id").asLong(), "done"), at(later)));

		JsonNode all = ok(team.kim().get("/api/projects/tasks9/tasks"));
		assertThat(titles(all)).containsExactly("가까운 마감", "늦은 마감", "마감 없음");
		assertThat(all.get("people").valueStream().map(JsonNode::asString).toList())
			.containsExactlyInAnyOrder("boss", "kim", "lee", "han");

		assertThat(titles(ok(team.kim().get("/api/projects/tasks9/tasks?assignee=lee")))).containsExactly("가까운 마감");
		assertThat(titles(ok(team.kim().get("/api/projects/tasks9/tasks?assignee=lee&assignee=kim"))))
			.containsExactly("가까운 마감", "마감 없음");
		assertThat(titles(ok(team.kim().get("/api/projects/tasks9/tasks?unassigned=true")))).containsExactly("늦은 마감");
		assertThat(titles(ok(team.kim().get("/api/projects/tasks9/tasks?assignee=kim&unassigned=true"))))
			.containsExactly("늦은 마감", "마감 없음");
		assertThat(titles(ok(team.kim().get("/api/projects/tasks9/tasks?status=open,taken,done,dropped"))))
			.containsExactly("가까운 마감", "늦은 마감", "마감 없음", "나중에 끝낸 일", "끝낸 일");
		assertThat(titles(ok(team.kim().get("/api/projects/tasks9/tasks?status=dropped&unassigned=true")))).containsExactly("끝낸 일");
		assertThat(titles(ok(team.kim().get("/api/projects/tasks9/tasks?assignee=nobody")))).isEmpty();
		String many = java.util.stream.IntStream.rangeClosed(1, 51).mapToObj(i -> "assignee=p" + i)
			.collect(java.util.stream.Collectors.joining("&"));
		assertThat(error(team.kim().get("/api/projects/tasks9/tasks?" + many), 400)).isEqualTo("invalid");
		assertThat(kims.get("assignee").asString()).isEqualTo("kim");
		assertThat(late).isPositive();

		this.jdbc.update("UPDATE project_people SET status = 'left' WHERE project = 'tasks9' AND name = 'lee'");
		JsonNode afterLeave = ok(team.kim().get("/api/projects/tasks9/tasks"));
		assertThat(afterLeave.get("people").valueStream().map(JsonNode::asString).toList())
			.containsExactlyInAnyOrder("boss", "kim", "han", "lee");
		assertThat(titles(ok(team.kim().get("/api/projects/tasks9/tasks?assignee=lee")))).containsExactly("가까운 마감");
	}

	private static java.util.List<String> titles(JsonNode list) {
		return list.get("tasks").valueStream().map(t -> t.get("title").asString()).toList();
	}

	private static Map<String, Object> dates(JsonNode task, String startOn, String dueOn) {
		Map<String, Object> body = at(task);
		body.put("startOn", startOn);
		body.put("dueOn", dueOn);
		return body;
	}

	@Test
	void 백_건을_넘으면_백_건만_주고_전체_수를_알린다() throws Exception {
		Team team = team("taskslong");
		for (int i = 0; i < 101; i++) {
			this.jdbc.update("INSERT INTO tasks(project,title,body,status,created_by,created_via,created_at,updated_by,updated_at) "
					+ "VALUES('taskslong',?,'','open','kim','human',1,'kim',1)", "일 " + i);
		}
		JsonNode mine = ok(team.kim().post("/api/projects/taskslong/tasks", Map.of("title", "맡은 일")));
		ok(team.kim().post(path("taskslong", mine.get("id").asLong(), "take"), at(mine)));

		JsonNode all = ok(team.kim().get("/api/projects/taskslong/tasks"));
		assertThat(all.get("tasks")).hasSize(100);
		assertThat(all.get("total").asInt()).isEqualTo(102);
		assertThat(ok(team.kim().get("/api/projects/taskslong/tasks?unassigned=true")).get("total").asInt()).isEqualTo(101);
		assertThat(ok(team.kim().get("/api/projects/taskslong/tasks?assignee=kim")).get("total").asInt()).isEqualTo(1);
	}

	@Test
	void Spring이_상태를_정한_요청_오류는_500이_아니라_그_상태로_돌려준다() throws Exception {
		Browser boss = signedIn("boss@garlic.test");

		HttpResponse<String> wrongType = boss.postAs("/api/projects", "text/plain", "key=x");

		assertThat(wrongType.statusCode()).as(wrongType.body()).isEqualTo(415);
		assertThat(boss.json(wrongType).get("error").asString()).isEqualTo("invalid");
	}

	private Team team(String key) throws Exception {
		Browser boss = signedIn("boss@garlic.test");
		HttpResponse<String> made = boss.post("/api/projects", Map.of("key", key, "label", key + " 프로젝트"));
		assertThat(made.statusCode()).as(made.body()).isEqualTo(200);
		return new Team(boss, join(boss, key, "kim@garlic.test", "member"), join(boss, key, "lee@garlic.test", "member"),
				join(boss, key, "han@garlic.test", "approver"));
	}

	private Browser signedIn(String email) throws Exception {
		Browser b = new Browser(this.port);
		HttpResponse<String> done = b.login(email);
		assertThat(done.statusCode()).as(done.body()).isEqualTo(302);
		return b;
	}

	private Browser join(Browser owner, String key, String email, String role) throws Exception {
		HttpResponse<String> sent = owner.post("/api/projects/" + key + "/invites", Map.of("email", email, "role", role));
		assertThat(sent.statusCode()).as(sent.body()).isEqualTo(200);
		String link = owner.json(sent).get("inviteUrl").asString();
		Browser b = new Browser(this.port);
		assertThat(b.get(Browser.path(link)).statusCode()).isEqualTo(303);
		assertThat(b.cookies).containsKey(SessionService.INVITE_COOKIE);
		assertThat(b.login(email, email.substring(0, email.indexOf('@')), true, "/invite").statusCode()).isEqualTo(302);
		HttpResponse<String> accepted = b.post("/api/invite/accept", null);
		assertThat(accepted.statusCode()).as(accepted.body()).isEqualTo(200);
		return b;
	}

	private static String path(String key, long id, String action) {
		return "/api/projects/" + key + "/tasks/" + id + "/" + action;
	}

	private static Map<String, Object> at(JsonNode task) {
		Map<String, Object> body = new HashMap<>();
		body.put("updatedAt", task.get("updatedAt").asLong());
		return body;
	}

	private JsonNode ok(HttpResponse<String> response) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return new Browser(this.port).json(response);
	}

	private String error(HttpResponse<String> response, int status) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		JsonNode body = new Browser(this.port).json(response);
		assertThat(body.get("message").asString()).isNotBlank();
		return body.get("error").asString();
	}

}
