package garlic.worklog.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.List;

import garlic.TestDb;
import garlic.TestTeam;
import garlic.login.controller.Browser;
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
class LogControllerTest {

	private static final long H = 3_600_000L;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void 팀원도_작업_기록을_거르고_나눠_읽으며_답은_승인자와_같다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "hlogs1");
		TestTeam.make(this.port, "hlogs2");
		long now = System.currentTimeMillis();
		long first = log("hlogs1", "kim", "frontend", "로그인 화면", "backend", "토큰 갱신 API가 필요하다", "feat/login",
				now - 3 * H);
		long second = log("hlogs1", "lee", "backend", "토큰 API", null, null, "feat/token", now - 2 * H);
		long third = log("hlogs1", "kim", "qa", "시험 계획", null, null, null, now - H);
		long elsewhere = log("hlogs2", "kim", "backend", "다른 프로젝트", null, null, null, now);

		JsonNode all = ok(team.kim().get(logs("hlogs1")));
		assertThat(all.get("total").asInt()).isEqualTo(3);
		assertThat(all.get("offset").asInt()).isZero();
		assertThat(all.get("limit").asInt()).isEqualTo(30);
		assertThat(ids(all)).containsExactly(third, second, first).doesNotContain(elsewhere);
		JsonNode handoff = all.get("items").get(2);
		assertThat(handoff.get("author").asString()).isEqualTo("kim");
		assertThat(handoff.get("nextRole").asString()).isEqualTo("backend");
		assertThat(handoff.get("handoffNote").asString()).isEqualTo("토큰 갱신 API가 필요하다");
		assertThat(handoff.get("branch").asString()).isEqualTo("feat/login");

		assertThat(ids(ok(team.kim().get(logs("hlogs1") + "?role=backend")))).containsExactly(second, first);
		assertThat(ids(ok(team.kim().get(logs("hlogs1") + "?q=feat/token")))).containsExactly(second);
		assertThat(ids(ok(team.kim().get(logs("hlogs1") + "?limit=1&offset=1")))).containsExactly(second);
		assertThat(ok(team.kim().get(logs("hlogs1") + "?limit=1000&offset=-5")).get("limit").asInt()).isEqualTo(100);

		for (String query : List.of("", "?role=backend", "?q=feat/token", "?limit=1&offset=1")) {
			assertThat(ok(team.kim().get(logs("hlogs1") + query))).isEqualTo(ok(team.han().get(logs("hlogs1") + query)));
		}

		assertThat(error(team.kim().get(logs("hlogs1") + "?role=devops"), 400)).isEqualTo("invalid");
		assertThat(error(team.kim().get(logs("hlogs1") + "?limit=abc"), 400)).isEqualTo("invalid");
	}

	@Test
	void 작업_기록은_남긴_도구와_바꾼_것과_근거_항목을_같이_준다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "hlogs5");
		long now = System.currentTimeMillis();
		this.jdbc.update("INSERT INTO items(project,title,kind,status,summary,body,reason,author,via,approved_by,"
				+ "approved_at,created_at,updated_at,updated_by,updated_via) VALUES ('hlogs5','근거 항목','term','valid',"
				+ "'요약','','','lee','human','boss',?,?,?,'lee','human')", now, now, now);
		long item = this.jdbc.queryForObject("SELECT id FROM items WHERE project = 'hlogs5'", Long.class);
		long linked = log("hlogs5", "kim", "frontend", "근거가 있는 기록", null, null, null, now - H);
		this.jdbc.update("INSERT INTO work_log_items(log_id, item_id, project) VALUES (?,?,'hlogs5')", linked, item);
		this.jdbc.update("INSERT INTO work_logs(project,author,agent_role,tool,summary,changed,created_at) "
				+ "VALUES ('hlogs5','lee','backend','Codex','근거가 없는 기록','시험용 변경.',?)", now - 2 * H);
		long plain = this.jdbc.queryForObject("SELECT id FROM work_logs WHERE project = 'hlogs5' AND tool = 'Codex'",
				Long.class);

		JsonNode all = ok(team.kim().get(logs("hlogs5")));

		assertThat(ids(all)).containsExactly(linked, plain);
		JsonNode first = all.get("items").get(0);
		assertThat(first.get("tool").isNull()).isTrue();
		assertThat(first.get("changed").asString()).isEqualTo("시험용 변경.");
		assertThat(first.get("items")).hasSize(1);
		assertThat(first.get("items").get(0).get("id").asLong()).isEqualTo(item);
		assertThat(first.get("items").get(0).get("title").asString()).isEqualTo("근거 항목");
		JsonNode second = all.get("items").get(1);
		assertThat(second.get("tool").asString()).isEqualTo("Codex");
		assertThat(second.get("items")).isEmpty();
		assertThat(second.get("nextRole").isNull()).isTrue();
	}

	@Test
	void 자리가_없는_사람은_작업_기록을_읽지_못하고_404다() throws Exception {
		TestTeam.make(this.port, "hlogs3");
		TestTeam other = TestTeam.make(this.port, "hlogs4");
		Browser outsider = TestTeam.join(this.port, other.boss(), "hlogs4", "park@garlic.test", "approver");
		log("hlogs3", "kim", "backend", "남이 보면 안 되는 기록", null, null, null, System.currentTimeMillis());

		assertThat(error(outsider.get(logs("hlogs3")), 404)).isEqualTo("not_found");
		assertThat(error(new Browser(this.port).get(logs("hlogs3")), 401)).isEqualTo("login_required");
	}

	private long log(String project, String author, String role, String summary, String nextRole, String note,
			String branch, long createdAt) {
		this.jdbc.update("INSERT INTO work_logs(project,author,agent_role,summary,changed,next_role,handoff_note,branch,"
				+ "created_at) VALUES (?,?,?,?,'시험용 변경.',?,?,?,?)", project, author, role, summary, nextRole, note,
				branch, createdAt);
		return this.jdbc.queryForObject("SELECT max(id) FROM work_logs WHERE project = ? AND summary = ?", Long.class,
				project, summary);
	}

	private static String logs(String key) {
		return "/api/projects/" + key + "/logs";
	}

	private static List<Long> ids(JsonNode list) {
		return list.get("items").valueStream().map(node -> node.get("id").asLong()).toList();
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
