package garlic.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import garlic.McpTestClient;
import garlic.TestDb;
import garlic.TestItems;
import garlic.claim.repository.ClaimRepository;
import garlic.project.dto.ProjectPathsDto;
import garlic.project.repository.ProjectRepository;
import garlic.task.repository.TaskRepository;
import garlic.webhook.service.GithubSignature;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = "garlic.tokens=kim:test-token-kim:game|demo")
class GithubWebhookControllerTest {

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	private static final String SECRET = "w".repeat(40);

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private DataSource dataSource;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private ProjectRepository projects;

	@Autowired
	private TaskRepository tasks;

	@Autowired
	private ClaimRepository claims;

	@Test
	void 비밀값이_없으면_404_서명이_틀리면_401_맞으면_204다() throws Exception {
		TestItems.twoProjects(this.jdbc, this.dataSource);
		byte[] body = "{\"zen\":\"Keep it logically awesome.\"}".getBytes(StandardCharsets.UTF_8);
		this.projects.setWebhookSecret("demo", null, "test", System.currentTimeMillis());
		assertThat(post("demo", GithubSignature.sign(SECRET, body), body)).isEqualTo(404);
		assertThat(post("nothing", GithubSignature.sign(SECRET, body), body)).isEqualTo(404);

		this.projects.setWebhookSecret("game", SECRET, "test", System.currentTimeMillis());
		assertThat(post("game", null, body)).isEqualTo(401);
		assertThat(post("game", GithubSignature.sign("x".repeat(40), body), body)).isEqualTo(401);
		assertThat(post("game", "sha1=abc", body)).isEqualTo(401);
		assertThat(post("game", GithubSignature.sign(SECRET, body), body)).isEqualTo(204);
	}

	@Test
	void 마지막에_적은_PR이_머지되면_맡은_일이_머지로_끝난다() throws Exception {
		TestItems.twoProjects(this.jdbc, this.dataSource);
		person("kim");
		this.projects.setWebhookSecret("game", SECRET, "test", System.currentTimeMillis());
		long single = taken("하나");
		log(single, "https://github.com/team/game/pull/71");
		long split = taken("둘로 나눈 일");
		log(split, "72");
		log(split, "73");
		long otherRepo = taken("다른 저장소");
		log(otherRepo, "https://github.com/team/other/pull/71");

		assertThat(event("game", "opened", true, 71)).isEqualTo(204);
		assertThat(event("game", "closed", false, 71)).isEqualTo(204);
		assertThat(status(single)).isEqualTo("taken");

		assertThat(event("game", "closed", true, 71)).isEqualTo(204);
		assertThat(event("game", "closed", true, 72)).isEqualTo(204);
		assertThat(this.jdbc.queryForMap("SELECT status, closed_by FROM tasks WHERE id = ?", single))
			.containsEntry("status", "done").containsEntry("closed_by", "머지");
		assertThat(status(split)).as("뒤에 적은 PR 73이 남았다").isEqualTo("taken");
		assertThat(status(otherRepo)).isEqualTo("taken");

		assertThat(event("game", "closed", true, 73)).isEqualTo(204);
		assertThat(status(split)).isEqualTo("done");
	}

	@Test
	void 머지된_뒤에_PR을_적어도_맡은_일이_끝난다() throws Exception {
		TestItems.twoProjects(this.jdbc, this.dataSource);
		person("kim");
		this.projects.setWebhookSecret("game", SECRET, "test", System.currentTimeMillis());
		assertThat(event("game", "closed", true, 91)).isEqualTo(204);
		assertThat(event("game", "closed", false, 92)).isEqualTo(204);

		long late = taken("머지 뒤에 적은 일");
		assertThat(logWork(late, "#91")).contains("이미 머지돼서 할 일을 끝냈다").doesNotContain("끝내기를 눌러");
		assertThat(this.jdbc.queryForMap("SELECT status, closed_by FROM tasks WHERE id = ?", late))
			.containsEntry("status", "done").containsEntry("closed_by", "머지");

		long open = taken("아직 머지되지 않은 일");
		assertThat(logWork(open, "https://github.com/team/game/pull/92")).contains("끝내기를 눌러");
		assertThat(logWork(open, "PR 91, 92")).as("하나만 머지됐다").contains("끝내기를 눌러");
		assertThat(logWork(open, "https://github.com/team/other/pull/91")).as("다른 저장소").contains("끝내기를 눌러");
		assertThat(status(open)).isEqualTo("taken");

		// 저장소가 여럿이면 번호만으로는 어느 저장소의 PR인지 모른다
		this.projects.setPaths("game", new ProjectPathsDto(List.of("team/game", "team/other"), List.of()), "test",
				System.currentTimeMillis());
		try {
			assertThat(logWork(open, "91")).contains("끝내기를 눌러");
			assertThat(logWork(open, "https://github.com/Team/Game/pull/91")).contains("할 일을 끝냈다");
		}
		finally {
			this.projects.setPaths("game", ProjectPathsDto.EMPTY, "test", System.currentTimeMillis());
		}
	}

	private String logWork(long task, String pr) throws Exception {
		McpTestClient mcp = new McpTestClient(this.port);
		McpTestClient.ToolResult result = mcp.callTool("game", "test-token-kim", mcp.openSession("game", "test-token-kim"), "log_work",
				Map.of("agent_role", "backend", "summary", "기록", "changed", "바꾼 것", "task_id", task, "pr", pr));
		assertThat(result.isError()).as(result.text()).isFalse();
		return result.text();
	}

	private int event(String project, String action, boolean merged, long number) throws Exception {
		return event(project, action, merged, number, "feat/pr-" + number);
	}

	private int event(String project, String action, boolean merged, long number, String branch) throws Exception {
		byte[] body = ("{\"action\":\"" + action + "\",\"pull_request\":{\"number\":" + number + ",\"merged\":" + merged
				+ ",\"head\":{\"ref\":\"" + branch + "\"}},\"repository\":{\"full_name\":\"team/game\"}}")
			.getBytes(StandardCharsets.UTF_8);
		HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + "/hooks/github/" + project))
			.header("Content-Type", "application/json")
			.header("X-GitHub-Event", "pull_request")
			.header("X-Hub-Signature-256", GithubSignature.sign(SECRET, body))
			.POST(HttpRequest.BodyPublishers.ofByteArray(body))
			.build();
		return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
	}

	@Test
	void 머지된_브랜치의_작업_중_표시가_풀린다() throws Exception {
		TestItems.twoProjects(this.jdbc, this.dataSource);
		this.projects.setWebhookSecret("game", SECRET, "test", System.currentTimeMillis());
		long now = System.currentTimeMillis();
		long merged = this.claims.insert("game", "kim", "backend", "feat/merged-branch", "고치기", now, now + 3_600_000L);
		long other = this.claims.insert("game", "kim", "backend", "feat/still-open", "고치기", now, now + 3_600_000L);

		assertThat(event("game", "closed", false, 81, "feat/still-open")).isEqualTo(204);
		assertThat(event("game", "closed", true, 80, "feat/merged-branch")).isEqualTo(204);

		assertThat(this.jdbc.queryForMap("SELECT status, release_reason, released_by FROM work_claims WHERE id = ?", merged))
			.containsEntry("status", "released").containsEntry("release_reason", "done").containsEntry("released_by", "머지");
		assertThat(this.jdbc.queryForObject("SELECT status FROM work_claims WHERE id = ?", String.class, other))
			.as("머지 없이 닫힌 PR의 브랜치는 그대로").isEqualTo("active");
	}

	private long taken(String title) {
		long now = System.currentTimeMillis();
		long id = this.tasks.insert("game", title, "", "backend", null, null, "kim", "human", null, now);
		assertThat(this.tasks.take("game", id, "kim", null, now, now + 1)).isEqualTo(1);
		return id;
	}

	private void log(long task, String pr) {
		this.jdbc.update("INSERT INTO work_logs(project,author,agent_role,summary,changed,pr,task_id,created_at) "
				+ "VALUES ('game','kim','backend','기록','바꾼 것',?,?,?)", pr, task, System.currentTimeMillis());
	}

	private String status(long task) {
		return this.jdbc.queryForObject("SELECT status FROM tasks WHERE id = ?", String.class, task);
	}

	private void person(String name) {
		if (this.jdbc.queryForObject("SELECT count(*) FROM project_people WHERE project = 'game' AND name = ?", Long.class,
				name) > 0) {
			return;
		}
		long at = System.currentTimeMillis();
		String email = name + "@garlic.test";
		if (this.jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Long.class, email) == 0) {
			this.jdbc.update("INSERT INTO users(email,name,created_at,updated_at) VALUES (?,?,?,?)", email, name, at, at);
		}
		long user = this.jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
		this.jdbc.update("INSERT INTO project_people(project,user_id,name,role,created_by,created_at,updated_by,updated_at) "
				+ "VALUES ('game',?,?,'owner','test',?,'test',?)", user, name, at, at);
	}

	private int post(String project, String signature, byte[] body) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + "/hooks/github/" + project))
			.header("Content-Type", "application/json")
			.header("X-GitHub-Event", "ping")
			.POST(HttpRequest.BodyPublishers.ofByteArray(body));
		if (signature != null) {
			request.header("X-Hub-Signature-256", signature);
		}
		return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
	}

}
