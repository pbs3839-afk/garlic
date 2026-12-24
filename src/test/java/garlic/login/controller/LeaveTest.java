package garlic.login.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import garlic.McpTestClient;
import garlic.TestDb;
import garlic.TestTeam;
import garlic.auth.Tokens;
import garlic.login.repository.LoginSessionRepository;
import garlic.login.service.FakeProvider;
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
class LeaveTest {

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private LoginSessionRepository sessions;

	private String error(HttpResponse<String> response, int status) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		JsonNode body = new Browser(this.port).json(response);
		assertThat(body.get("message").asString()).isNotBlank();
		return body.get("error").asString();
	}

	private long userId(String email) {
		return this.jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
	}

	private List<String> googleSubs(long userId) {
		return this.jdbc.queryForList("SELECT google_sub FROM user_google_accounts WHERE user_id = ?", String.class, userId);
	}

	@Test
	void 탈퇴하면_계정을_가리고_세션과_토큰을_끊고_남긴_할_일은_그대로_둔다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "bye1");
		Browser kim = team.kim();
		Browser kimPhone = TestTeam.signedIn(this.port, "kim@garlic.test");
		String token = kim.json(kim.post("/api/projects/bye1/agent-tokens", Map.of("label", "kim 노트북")))
			.get("token")
			.asString();
		assertThat(kim.post("/api/projects/bye1/tasks", Map.of("title", "kim이 남긴 할 일")).statusCode()).isEqualTo(200);
		long before = userId("kim@garlic.test");
		assertThat(googleSubs(before)).containsExactly(FakeProvider.subject("kim@garlic.test"));
		McpTestClient mcp = new McpTestClient(this.port);
		assertThat(mcp.post("bye1", token, null, McpTestClient.INITIALIZE).statusCode()).isEqualTo(200);

		HttpResponse<String> left = kim.post("/api/me/leave", null);
		assertThat(left.statusCode()).as(left.body()).isEqualTo(204);
		assertThat(kim.cookies).doesNotContainKey(SessionService.COOKIE);
		assertThat(error(kimPhone.get("/api/me"), 401)).isEqualTo("login_required");
		assertThat(mcp.post("bye1", token, null, McpTestClient.INITIALIZE).statusCode()).isEqualTo(401);
		assertThat(googleSubs(before)).isEmpty();
		assertThat(this.jdbc.queryForMap("SELECT email, name FROM users WHERE id = ?", before))
			.containsEntry("email", null)
			.containsEntry("name", "");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM login_sessions WHERE user_id = ? AND ended_at IS NULL",
				Integer.class, before)).isZero();
		assertThat(this.jdbc.queryForObject("SELECT status FROM project_people WHERE project = 'bye1' AND user_id = ?",
				String.class, before)).isEqualTo("left");
		assertThat(team.boss().json(team.boss().get("/api/projects/bye1/people")).toString())
			.doesNotContain("kim@garlic.test");
		assertThat(team.boss().json(team.boss().get("/api/projects/bye1/tasks")).toString()).contains("kim이 남긴 할 일")
			.contains("\"createdBy\":\"kim\"");

		Browser again = TestTeam.signedIn(this.port, "kim@garlic.test");
		assertThat(userId("kim@garlic.test")).isNotEqualTo(before);
		assertThat(googleSubs(userId("kim@garlic.test"))).containsExactly(FakeProvider.subject("kim@garlic.test"));
		assertThat(again.json(again.get("/api/me")).get("projects").size()).isZero();
		assertThat(error(again.get("/api/projects/bye1"), 404)).isEqualTo("not_found");
		assertThat(mcp.post("bye1", token, null, McpTestClient.INITIALIZE).statusCode()).isEqualTo(401);

		long now = System.currentTimeMillis();
		this.sessions.insert(before, Tokens.hash("test-session-after-leave"), now, now + 3_600_000L);
		Browser raced = new Browser(this.port);
		raced.cookies.put(SessionService.COOKIE, "test-session-after-leave");
		assertThat(error(raced.get("/api/me"), 401)).isEqualTo("login_required");
	}

	private Map<String, Object> inviteRow(String tokenHash) {
		return this.jdbc.queryForMap("SELECT email, status, ended_at FROM invites WHERE token_hash = ?", tokenHash);
	}

	private String invited(String project, String email, String status, Long endedBy, long createdAt) {
		String hash = Tokens.hash(Tokens.random());
		boolean open = "pending".equals(status);
		this.jdbc.update("INSERT INTO invites(project, email, role, token_hash, status, created_at, expires_at, ended_at, "
				+ "ended_by_user) VALUES (?, ?, 'member', ?, ?, ?, ?, ?, ?)", project, email, hash, status, createdAt,
				createdAt + 7 * 24 * 3600 * 1000L, open ? null : createdAt, endedBy);
		return hash;
	}

	@Test
	void 탈퇴하면_초대_기록의_메일도_지우고_열린_초대는_취소하고_남의_초대는_그대로_둔다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "bye3");
		Browser boss = team.boss();
		assertThat(boss.post("/api/projects", Map.of("key", "bye4", "label", "bye4 프로젝트")).statusCode()).isEqualTo(200);
		for (String email : List.of("kim@garlic.test", "other@garlic.test")) {
			assertThat(boss.post("/api/projects/bye4/invites", Map.of("email", email, "role", "member")).statusCode())
				.isEqualTo(200);
		}
		long kim = userId("kim@garlic.test");
		String expired = invited("bye4", "kim@garlic.test", "expired", null, 1);
		String oldEmail = invited("bye3", "kim-old@garlic.test", "accepted", kim, 1);

		assertThat(team.kim().post("/api/me/leave", null).statusCode()).isEqualTo(204);

		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM invites WHERE email LIKE 'kim%'", Integer.class)).isZero();
		assertThat(inviteRow(expired)).containsEntry("email", null).containsEntry("status", "expired");
		assertThat(inviteRow(oldEmail)).containsEntry("email", null).containsEntry("status", "accepted");
		assertThat(this.jdbc.queryForList("SELECT status FROM invites WHERE project = 'bye4' AND email IS NULL ORDER BY status",
				String.class)).containsExactly("canceled", "expired");
		String people = boss.json(boss.get("/api/projects/bye4/people")).toString();
		assertThat(people).contains("other@garlic.test").doesNotContain("kim").doesNotContain("null@");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM invites WHERE project = 'bye3' AND email = 'han@garlic.test'",
				Integer.class)).isEqualTo(1);

		assertThat(boss.post("/api/projects/bye4/invites", Map.of("email", "kim@garlic.test", "role", "member")).statusCode())
			.isEqualTo(200);
	}

	@Test
	void 변경_파일_0039는_이미_탈퇴한_사람의_초대_메일을_지우고_그_뒤의_초대는_둔다() throws Exception {
		Browser owner = TestTeam.signedIn(this.port, "owner5@garlic.test");
		assertThat(owner.post("/api/projects", Map.of("key", "bye5", "label", "bye5 프로젝트")).statusCode()).isEqualTo(200);
		this.jdbc.update("INSERT INTO users(email, name, created_at, updated_at) VALUES (NULL, '', 1, 100)");
		long gone = this.jdbc.queryForObject("SELECT max(id) FROM users WHERE email IS NULL AND updated_at = 100", Long.class);
		String accepted = invited("bye5", "gone@garlic.test", "accepted", gone, 10);
		String expired = invited("bye5", "gone@garlic.test", "expired", null, 20);
		String open = invited("bye5", "gone@garlic.test", "pending", null, 30);
		String later = invited("bye5", "gone@garlic.test", "expired", null, 200);
		String living = invited("bye5", "owner5@garlic.test", "accepted", userId("owner5@garlic.test"), 10);

		for (String part : Files.readString(Path.of("migrations/0039_invite_email_erase.sql")).split(";")) {
			if (part.contains("UPDATE invites")) {
				this.jdbc.update(part.substring(part.indexOf("UPDATE invites")));
			}
		}

		assertThat(inviteRow(accepted)).containsEntry("email", null).containsEntry("status", "accepted");
		assertThat(inviteRow(expired)).containsEntry("email", null).containsEntry("status", "expired");
		assertThat(inviteRow(open)).containsEntry("email", null)
			.containsEntry("status", "canceled")
			.containsEntry("ended_at", 100L);
		assertThat(inviteRow(later)).containsEntry("email", "gone@garlic.test");
		assertThat(inviteRow(living)).containsEntry("email", "owner5@garlic.test");
	}

	@Test
	void 닫지_않은_프로젝트의_주인이면_탈퇴를_거절하고_닫으면_탈퇴된다() throws Exception {
		Browser owner = TestTeam.signedIn(this.port, "owner2@garlic.test");
		HttpResponse<String> made = owner.post("/api/projects", Map.of("key", "bye2", "label", "bye2 프로젝트"));
		assertThat(made.statusCode()).as(made.body()).isEqualTo(200);

		HttpResponse<String> refused = owner.post("/api/me/leave", null);
		assertThat(error(refused, 409)).isEqualTo("owner_of_projects");
		assertThat(owner.json(refused).get("message").asString()).contains("bye2");
		assertThat(owner.get("/api/me").statusCode()).isEqualTo(200);

		assertThat(owner.post("/api/projects/bye2/close", Map.of("typedKey", "bye2")).statusCode()).isEqualTo(204);
		assertThat(owner.post("/api/me/leave", null).statusCode()).isEqualTo(204);
		assertThat(this.jdbc.queryForObject(
				"SELECT count(*) FROM project_people WHERE project = 'bye2' AND role = 'owner' AND status = 'active'",
				Integer.class)).isZero();
	}

}
