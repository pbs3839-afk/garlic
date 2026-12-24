package garlic.project.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

import garlic.McpTestClient;
import garlic.TestDb;
import garlic.auth.Tokens;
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
class AccountControllerTest {

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	private Browser signedIn(String email) throws Exception {
		Browser b = new Browser(this.port);
		HttpResponse<String> done = b.login(email);
		assertThat(done.statusCode()).as(done.body()).isEqualTo(302);
		return b;
	}

	private void create(Browser owner, String key) throws Exception {
		HttpResponse<String> made = owner.post("/api/projects", Map.of("key", key, "label", key + " 프로젝트"));
		assertThat(made.statusCode()).as(made.body()).isEqualTo(200);
	}

	private String invite(Browser owner, String key, String email, String role) throws Exception {
		HttpResponse<String> sent = owner.post("/api/projects/" + key + "/invites", Map.of("email", email, "role", role));
		assertThat(sent.statusCode()).as(sent.body()).isEqualTo(200);
		return owner.json(sent).get("inviteUrl").asString();
	}

	private Browser join(String link, String email) throws Exception {
		Browser b = new Browser(this.port);
		HttpResponse<String> opened = b.get(Browser.path(link));
		assertThat(opened.statusCode()).isEqualTo(303);
		assertThat(Browser.location(opened)).isEqualTo("/invite");
		assertThat(b.cookies).containsKey(SessionService.INVITE_COOKIE);
		assertThat(b.login(email, email.substring(0, email.indexOf('@')), true, "/invite").statusCode()).isEqualTo(302);
		HttpResponse<String> accepted = b.post("/api/invite/accept", null);
		assertThat(accepted.statusCode()).as(accepted.body()).isEqualTo(200);
		return b;
	}

	private String error(HttpResponse<String> response, int status) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		JsonNode body = new Browser(this.port).json(response);
		assertThat(body.get("message").asString()).isNotBlank();
		return body.get("error").asString();
	}

	@Test
	void 허락한_메일은_프로젝트를_만들고_주인이_된다() throws Exception {
		Browser boss = signedIn("boss@garlic.test");
		assertThat(boss.json(boss.get("/api/project-keys/made1")).get("ok").asBoolean()).isTrue();
		create(boss, "made1");

		JsonNode me = boss.json(boss.get("/api/me"));
		JsonNode made = null;
		for (JsonNode project : me.get("projects")) {
			if ("made1".equals(project.get("key").asString())) {
				made = project;
			}
		}
		assertThat(made).isNotNull();
		assertThat(made.get("label").asString()).isEqualTo("made1 프로젝트");
		assertThat(made.get("myRole").asString()).isEqualTo("owner");
		assertThat(made.get("spaceId").asString()).isEqualTo(me.get("spaces").get(0).get("id").asString());

		JsonNode project = boss.json(boss.get("/api/projects/made1"));
		assertThat(project.get("roles")).hasSize(7);
		assertThat(project.get("kinds")).hasSize(6);
		assertThat(boss.json(boss.get("/api/project-keys/made1")).get("ok").asBoolean()).isFalse();
		assertThat(error(boss.post("/api/projects", Map.of("key", "made1", "label", "또")), 409)).isEqualTo("key_taken");
		assertThat(this.jdbc.queryForObject("SELECT name FROM project_people WHERE project = 'made1'", String.class))
			.isEqualTo("boss");
	}

	@Test
	void 틀린_키와_서버가_쓰는_키는_받지_않는다() throws Exception {
		Browser boss = signedIn("boss@garlic.test");
		for (String key : List.of("Upper", "-dash", "has.dot", "a".repeat(41), "_template", "api", "admin", "invite")) {
			assertThat(error(boss.post("/api/projects", Map.of("key", key, "label", "x")), 400)).as(key).isEqualTo("invalid");
			assertThat(boss.json(boss.get("/api/project-keys/" + key)).get("ok").asBoolean()).as(key)
				.isFalse();
		}
		assertThat(error(boss.post("/api/projects", Map.of("key", "nolabel", "label", " ")), 400)).isEqualTo("invalid");
		assertThat(error(boss.post("/api/projects", Map.of("key", "secret1", "label", "garlic_m_abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG")), 400))
			.isEqualTo("invalid");
		assertThat(error(boss.post("/api/projects", Map.of("key", "tmpl", "label", "x", "templateId", "game")), 400))
			.isEqualTo("invalid");
		assertThat(error(boss.post("/api/projects", Map.of("key", "space1", "label", "x", "spaceId", "999999")), 403))
			.isEqualTo("not_your_space");
	}

	@Test
	void 기본_틀을_빈_글로_보내면_기본_틀로_만든다() throws Exception {
		Browser boss = signedIn("boss@garlic.test");
		for (String key : List.of("tmplblank", "tmplspace")) {
			String templateId = key.equals("tmplblank") ? "" : "  ";
			HttpResponse<String> made = boss.post("/api/projects", Map.of("key", key, "label", "x", "templateId", templateId));
			assertThat(made.statusCode()).as(made.body()).isEqualTo(200);
			assertThat(this.jdbc.queryForObject("SELECT count(*) FROM kinds WHERE project = ?", Integer.class, key)).isPositive();
		}
	}

	@Test
	void 초대로_들어온_사람도_프로젝트를_만들고_남의_프로젝트는_열지_못한다() throws Exception {
		Browser boss = signedIn("boss@garlic.test");
		create(boss, "private1");
		String link = invite(boss, "private1", "kim@garlic.test", "member");
		Browser kim = join(link, "kim@garlic.test");
		assertThat(kim.json(kim.get("/api/project-keys/private1")).get("ok").asBoolean()).isFalse();
		assertThat(kim.post("/api/projects", Map.of("key", "kim1", "label", "김의 프로젝트")).statusCode()).isEqualTo(200);
		assertThat(kim.json(kim.get("/api/projects/kim1")).get("myRole").asString()).isEqualTo("owner");
		assertThat(error(boss.get("/api/projects/kim1"), 404)).isEqualTo("not_found");

		Browser other = signedIn("boss2@garlic.test");
		for (String path : List.of("", "/overview", "/people", "/agent-tokens/1/connection")) {
			assertThat(error(other.get("/api/projects/private1" + path), 404)).as(path).isEqualTo("not_found");
		}
		assertThat(error(other.get("/api/projects/nothing-here"), 404)).isEqualTo("not_found");
		assertThat(other.get("/%61pi/me").statusCode()).isEqualTo(400);
		assertThat(other.get("/api/projects/%70rivate1").statusCode()).isEqualTo(400);
		assertThat(error(other.post("/api/projects/private1/agent-tokens", Map.of("label", "x")), 404)).isEqualTo("not_found");
		assertThat(error(other.post("/api/projects/private1/invites", Map.of("email", "z@garlic.test", "role", "member")), 404))
			.isEqualTo("not_found");
	}

	@Test
	void 초대_링크는_초대한_메일의_계정만_한_번_쓴다() throws Exception {
		Browser boss = signedIn("boss@garlic.test");
		create(boss, "inv1");
		HttpResponse<String> sent = boss.post("/api/projects/inv1/invites", Map.of("email", "Lee@Garlic.test", "role", "approver"));
		JsonNode invited = boss.json(sent);
		String link = invited.get("inviteUrl").asString();
		assertThat(link).startsWith(boss.origin() + "/invite/");
		String value = link.substring(link.lastIndexOf('/') + 1);
		assertThat(value).hasSize(43);
		assertThat(invited.get("person").get("status").asString()).isEqualTo("invited");
		assertThat(invited.get("person").get("email").asString()).isEqualTo("lee@garlic.test");
		assertThat(this.jdbc.queryForObject("SELECT token_hash FROM invites WHERE project='inv1'", String.class))
			.isEqualTo(Tokens.hash(value));
		assertThat(boss.get("/api/projects/inv1/people").body()).doesNotContain(value);
		assertThat(error(boss.post("/api/projects/inv1/invites", Map.of("email", "lee@garlic.test", "role", "member")), 409))
			.isEqualTo("invited_already");

		Browser wrong = signedIn("boss2@garlic.test");
		assertThat(wrong.get(Browser.path(link)).statusCode()).isEqualTo(303);
		JsonNode view = wrong.json(wrong.get("/api/invite"));
		assertThat(view.get("forMe").asBoolean()).isFalse();
		assertThat(view.get("email").asString()).isEqualTo("l**@garlic.test");
		assertThat(error(wrong.post("/api/invite/accept", null), 403)).isEqualTo("other_email");

		Browser lee = join(link, "lee@garlic.test");
		assertThat(lee.json(lee.get("/api/projects/inv1")).get("myRole").asString()).isEqualTo("approver");
		assertThat(lee.cookies).doesNotContainKey(SessionService.INVITE_COOKIE);

		Browser again = new Browser(this.port);
		assertThat(again.get(Browser.path(link)).statusCode()).isEqualTo(410);
		assertThat(error(boss.post("/api/projects/inv1/invites", Map.of("email", "lee@garlic.test", "role", "member")), 409))
			.isEqualTo("already_in");
	}

	@Test
	void 지어낸_링크와_취소한_초대는_받지_않는다() throws Exception {
		Browser anyone = new Browser(this.port);
		assertThat(anyone.get("/invite/made-up-invite-value-000000000000000000000").statusCode()).isEqualTo(404);
		assertThat(anyone.cookies).doesNotContainKey(SessionService.INVITE_COOKIE);

		Browser boss = signedIn("boss@garlic.test");
		create(boss, "inv2");
		HttpResponse<String> sent = boss.post("/api/projects/inv2/invites", Map.of("email", "han@garlic.test", "role", "member"));
		String link = boss.json(sent).get("inviteUrl").asString();
		long id = boss.json(sent).get("person").get("id").asLong();
		assertThat(boss.post("/api/projects/inv2/invites/" + id + "/cancel", null).statusCode()).isEqualTo(200);
		assertThat(error(boss.post("/api/projects/inv2/invites/" + id + "/cancel", null), 409)).isEqualTo("invite_closed");
		assertThat(new Browser(this.port).get(Browser.path(link)).statusCode()).isEqualTo(410);
		Browser cancelled = new Browser(this.port);
		cancelled.login("han@garlic.test");
		assertThat(cancelled.json(cancelled.get("/api/me")).get("projects")).isEmpty();
		assertThat(error(cancelled.get("/api/projects/inv2"), 404)).isEqualTo("not_found");

		String link2 = invite(boss, "inv2", "han@garlic.test", "member");
		Browser han = new Browser(this.port);
		han.get(Browser.path(link2));
		han.login("han@garlic.test", "han", true, "/invite");
		long id2 = this.jdbc.queryForObject("SELECT id FROM invites WHERE project='inv2' AND status='pending'", Long.class);
		boss.post("/api/projects/inv2/invites/" + id2 + "/cancel", null);
		assertThat(error(han.post("/api/invite/accept", null), 409)).isEqualTo("invite_closed");
	}

	@Test
	void 주인이_아니면_초대와_자리를_바꾸지_못한다() throws Exception {
		Browser boss = signedIn("boss@garlic.test");
		create(boss, "roles1");
		Browser kim = join(invite(boss, "roles1", "kim@garlic.test", "member"), "kim@garlic.test");
		long kimId = this.jdbc.queryForObject("SELECT id FROM project_people WHERE project='roles1' AND name='kim'", Long.class);
		long bossId = this.jdbc.queryForObject("SELECT id FROM project_people WHERE project='roles1' AND name='boss'", Long.class);

		assertThat(error(kim.post("/api/projects/roles1/invites", Map.of("email", "x@garlic.test", "role", "member")), 403))
			.isEqualTo("owner_only");
		assertThat(error(kim.patch("/api/projects/roles1/people/" + kimId, Map.of("role", "approver")), 403))
			.isEqualTo("owner_only");
		assertThat(error(kim.post("/api/projects/roles1/owner", Map.of("personId", kimId, "typedKey", "roles1")), 403))
			.isEqualTo("owner_only");

		invite(boss, "roles1", "lee@garlic.test", "member");
		long invited = this.jdbc.queryForObject("SELECT id FROM invites WHERE project='roles1' AND status='pending'", Long.class);
		String cancel = "/api/projects/roles1/invites/" + invited + "/cancel";
		assertThat(error(kim.post(cancel, null), 403)).isEqualTo("owner_only");

		assertThat(boss.patch("/api/projects/roles1/people/" + kimId, Map.of("role", "approver")).statusCode()).isEqualTo(200);
		assertThat(error(kim.post(cancel, null), 403)).as("승인자도 초대를 취소하지 못한다").isEqualTo("owner_only");
		assertThat(this.jdbc.queryForObject("SELECT status FROM invites WHERE id = ?", String.class, invited)).isEqualTo("pending");
		assertThat(error(boss.patch("/api/projects/roles1/people/" + bossId, Map.of("role", "member")), 409))
			.isEqualTo("owner_fixed");
		assertThat(error(boss.patch("/api/projects/roles1/people/" + kimId, Map.of("role", "owner")), 400)).isEqualTo("invalid");
		assertThat(error(boss.post("/api/projects/roles1/invites", Map.of("email", "x@garlic.test", "role", "owner")), 400))
			.isEqualTo("invalid");
		assertThat(error(boss.post("/api/projects/roles1/invites", Map.of("email", "not-mail", "role", "member")), 400))
			.isEqualTo("invalid");
	}

	@Test
	void 주인은_팀원을_내보내고_그_사람의_에이전트_토큰은_바로_막힌다() throws Exception {
		Browser boss = signedIn("boss@garlic.test");
		create(boss, "rm1");
		Browser kim = join(invite(boss, "rm1", "kim@garlic.test", "member"), "kim@garlic.test");
		Browser lee = join(invite(boss, "rm1", "lee@garlic.test", "approver"), "lee@garlic.test");
		long kimId = this.jdbc.queryForObject("SELECT id FROM project_people WHERE project='rm1' AND name='kim'", Long.class);
		long bossId = this.jdbc.queryForObject("SELECT id FROM project_people WHERE project='rm1' AND name='boss'", Long.class);
		String token = kim.json(kim.post("/api/projects/rm1/agent-tokens", Map.of("label", "kim 노트북"))).get("token").asString();
		McpTestClient mcp = new McpTestClient(this.port);
		assertThat(mcp.post("rm1", token, null, McpTestClient.INITIALIZE).statusCode()).isEqualTo(200);

		assertThat(error(lee.post("/api/projects/rm1/people/" + kimId + "/remove", null), 403)).isEqualTo("owner_only");
		assertThat(error(boss.post("/api/projects/rm1/people/" + bossId + "/remove", null), 409)).isEqualTo("owner_fixed");
		assertThat(error(boss.post("/api/projects/rm1/people/999999/remove", null), 404)).isEqualTo("not_found");
		assertThat(error(boss.post("/api/projects/rm1/people/abc/remove", null), 400)).isEqualTo("invalid");

		assertThat(boss.post("/api/projects/rm1/people/" + kimId + "/remove", null).statusCode()).isEqualTo(204);

		assertThat(mcp.post("rm1", token, null, McpTestClient.INITIALIZE).statusCode()).isEqualTo(401);
		assertThat(error(kim.get("/api/projects/rm1"), 404)).isEqualTo("not_found");
		assertThat(boss.json(boss.get("/api/projects/rm1/people")).toString()).doesNotContain("kim@garlic.test");
		assertThat(this.jdbc.queryForObject("SELECT status FROM members WHERE project='rm1' AND label='kim 노트북'", String.class))
			.isEqualTo("revoked");
		assertThat(error(boss.post("/api/projects/rm1/people/" + kimId + "/remove", null), 404)).isEqualTo("not_found");

		join(invite(boss, "rm1", "kim@garlic.test", "member"), "kim@garlic.test");
		assertThat(kim.get("/api/projects/rm1").statusCode()).isEqualTo(200);
		assertThat(mcp.post("rm1", token, null, McpTestClient.INITIALIZE).statusCode()).isEqualTo(401);
	}

	@Test
	void 본문이_비었거나_JSON이_아니면_400으로_거절한다() throws Exception {
		Browser boss = signedIn("boss@garlic.test");
		create(boss, "empty1");
		for (String path : List.of("/api/projects", "/api/projects/empty1/invites", "/api/projects/empty1/tasks",
				"/api/projects/empty1/owner", "/api/projects/empty1/agent-tokens")) {
			for (String body : List.of("", "null", "[]", "{bad")) {
				assertThat(error(boss.postText(path, body), 400)).as(path + " [" + body + "]").isEqualTo("invalid");
			}
		}
	}

	@Test
	void 주인은_프로젝트_키를_다시_적어야_넘기고_넘긴_사람은_승인자가_된다() throws Exception {
		Browser boss = signedIn("boss@garlic.test");
		create(boss, "own1");
		Browser kim = join(invite(boss, "own1", "kim@garlic.test", "member"), "kim@garlic.test");
		long kimId = this.jdbc.queryForObject("SELECT id FROM project_people WHERE project='own1' AND name='kim'", Long.class);

		assertThat(error(boss.post("/api/projects/own1/owner", Map.of("personId", kimId, "typedKey", "own")), 400))
			.isEqualTo("invalid");
		assertThat(error(boss.post("/api/projects/own1/owner", Map.of("personId", 999999, "typedKey", "own1")), 404))
			.isEqualTo("not_found");
		assertThat(boss.post("/api/projects/own1/owner", Map.of("personId", kimId, "typedKey", "own1")).statusCode())
			.isEqualTo(200);

		assertThat(kim.json(kim.get("/api/projects/own1")).get("myRole").asString()).isEqualTo("owner");
		assertThat(boss.json(boss.get("/api/projects/own1")).get("myRole").asString()).isEqualTo("approver");
		assertThat(error(boss.post("/api/projects/own1/invites", Map.of("email", "x@garlic.test", "role", "member")), 403))
			.isEqualTo("owner_only");
		assertThat(this.jdbc.queryForObject(
				"SELECT count(*) FROM project_people WHERE project='own1' AND role='owner' AND status='active'", Integer.class))
			.isEqualTo(1);
	}

	@Test
	void 주인인_프로젝트가_20개인_사람에게는_주인을_넘기지_못하고_주인_초대도_받지_못한다() throws Exception {
		Browser boss = signedIn("boss@garlic.test");
		create(boss, "own20");
		Browser rich = join(invite(boss, "own20", "rich@garlic.test", "member"), "rich@garlic.test");
		for (int i = 1; i <= 20; i++) {
			create(rich, "rich" + i);
		}
		long richId = this.jdbc.queryForObject("SELECT id FROM project_people WHERE project='own20' AND name='rich'", Long.class);

		assertThat(error(boss.post("/api/projects/own20/owner", Map.of("personId", richId, "typedKey", "own20")), 409))
			.isEqualTo("too_many_projects");
		assertThat(boss.json(boss.get("/api/projects/own20")).get("myRole").asString()).isEqualTo("owner");
		assertThat(rich.json(rich.get("/api/projects/own20")).get("myRole").asString()).isEqualTo("member");

		String link = invite(boss, "own20", "rich2@garlic.test", "member");
		Browser rich2 = signedIn("rich2@garlic.test");
		for (int i = 1; i <= 20; i++) {
			create(rich2, "rich2x" + i);
		}
		this.jdbc.update("UPDATE invites SET role = 'owner', created_by_user = NULL WHERE project = 'own20' AND email = 'rich2@garlic.test'");
		Browser invited = new Browser(this.port);
		assertThat(invited.get(Browser.path(link)).statusCode()).isEqualTo(303);
		assertThat(invited.login("rich2@garlic.test", "rich2", true, "/invite").statusCode()).isEqualTo(302);
		assertThat(error(invited.post("/api/invite/accept", null), 409)).isEqualTo("too_many_projects");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM project_people WHERE project='own20' AND name='rich2'",
				Integer.class)).isZero();
		assertThat(boss.json(boss.get("/api/projects/own20")).get("myRole").asString()).isEqualTo("owner");
	}

	@Test
	void 에이전트용_토큰을_발급하면_MCP가_열리고_연결이_보이고_폐기하면_닫힌다() throws Exception {
		Browser boss = signedIn("boss@garlic.test");
		create(boss, "agent1");
		HttpResponse<String> issued = boss.post("/api/projects/agent1/agent-tokens", Map.of("label", "집 노트북"));
		assertThat(issued.statusCode()).as(issued.body()).isEqualTo(200);
		String token = boss.json(issued).get("token").asString();
		long id = boss.json(issued).get("id").asLong();
		assertThat(token).startsWith("garlic_m_");
		assertThat(boss.get("/api/projects/agent1/people").body()).doesNotContain(token).contains("집 노트북");
		assertThat(boss.json(boss.get("/api/projects/agent1/agent-tokens/" + id + "/connection")).get("state").asString())
			.isEqualTo("waiting");

		McpTestClient mcp = new McpTestClient(this.port);
		String session = mcp.openSession("agent1", token);
		McpTestClient.ToolResult brief = mcp.callTool("agent1", token, session, "brief", Map.of("role", "backend"));
		assertThat(brief.isError()).as(brief.text()).isFalse();
		assertThat(brief.text()).contains("호출한 사람: boss");
		assertThat(mcp.post("game", token, null, McpTestClient.INITIALIZE).statusCode()).isIn(401, 403);

		JsonNode connection = boss.json(boss.get("/api/projects/agent1/agent-tokens/" + id + "/connection"));
		assertThat(connection.get("state").asString()).isEqualTo("connected");
		assertThat(connection.get("lastCallAt").asLong()).isPositive();
		JsonNode overview = boss.json(boss.get("/api/projects/agent1/overview"));
		assertThat(overview.get("computers").asInt()).isEqualTo(1);
		assertThat(overview.get("connectedTokens").asInt()).isEqualTo(1);
		assertThat(overview.get("agents").asInt()).isZero();
		McpTestClient.ToolResult claimed = mcp.callTool("agent1", token, session, "claim_area",
				Map.of("agent_role", "backend", "branch", "feat/login", "areas", List.of("src/server/auth"), "summary", "로그인"));
		assertThat(claimed.isError()).as(claimed.text()).isFalse();
		assertThat(boss.json(boss.get("/api/projects/agent1/overview")).get("agents").asInt()).isEqualTo(1);

		assertThat(boss.post("/api/projects/agent1/agent-tokens/" + id + "/revoke", null).statusCode()).isEqualTo(200);
		assertThat(mcp.post("agent1", token, null, McpTestClient.INITIALIZE).statusCode()).isEqualTo(401);
		assertThat(error(boss.get("/api/projects/agent1/agent-tokens/" + id + "/connection"), 409)).isEqualTo("revoked");
	}

	@Test
	void 에이전트용_토큰은_다섯_개까지이고_남의_토큰은_주인만_폐기한다() throws Exception {
		Browser boss = signedIn("boss@garlic.test");
		create(boss, "agent2");
		Browser kim = join(invite(boss, "agent2", "kim@garlic.test", "member"), "kim@garlic.test");
		Browser lee = join(invite(boss, "agent2", "lee@garlic.test", "member"), "lee@garlic.test");

		long kimToken = 0;
		for (int i = 1; i <= 5; i++) {
			HttpResponse<String> issued = kim.post("/api/projects/agent2/agent-tokens", Map.of("label", "컴퓨터 " + i));
			assertThat(issued.statusCode()).isEqualTo(200);
			kimToken = kim.json(issued).get("id").asLong();
		}
		assertThat(error(kim.post("/api/projects/agent2/agent-tokens", Map.of("label", "여섯째")), 409))
			.isEqualTo("too_many_tokens");
		assertThat(error(kim.post("/api/projects/agent2/agent-tokens", Map.of("label", "")), 400)).isEqualTo("invalid");

		assertThat(error(lee.post("/api/projects/agent2/agent-tokens/" + kimToken + "/revoke", null), 403))
			.isEqualTo("not_yours");
		assertThat(error(lee.get("/api/projects/agent2/agent-tokens/" + kimToken + "/connection"), 403))
			.isEqualTo("not_yours");
		assertThat(boss.post("/api/projects/agent2/agent-tokens/" + kimToken + "/revoke", null).statusCode()).isEqualTo(200);
		assertThat(error(kim.post("/api/projects/agent2/agent-tokens/" + kimToken + "/revoke", null), 409))
			.isEqualTo("revoked_already");
		assertThat(kim.post("/api/projects/agent2/agent-tokens", Map.of("label", "다시")).statusCode()).isEqualTo(200);

		JsonNode people = kim.json(kim.get("/api/projects/agent2/people"));
		JsonNode kimRow = null;
		for (JsonNode person : people) {
			if ("kim".equals(person.get("name").asString())) {
				kimRow = person;
			}
		}
		assertThat(kimRow.get("tokens")).hasSize(5);
	}

	@Test
	void 로그인_세션으로는_옛_승인_주소도_MCP도_열지_못한다() throws Exception {
		Browser boss = signedIn("boss@garlic.test");
		create(boss, "rev1");
		Browser lee = join(invite(boss, "rev1", "lee@garlic.test", "approver"), "lee@garlic.test");

		assertThat(error(lee.get("/p/rev1/admin/api/session"), 401)).isEqualTo("token_missing");
		assertThat(error(boss.get("/p/rev1/admin/api/members"), 401)).isEqualTo("token_missing");
		Browser anon = new Browser(this.port);
		anon.cookies.putAll(lee.cookies);
		assertThat(anon.postWith("/p/rev1/mcp", Map.of(), lee.origin(), lee.csrf).statusCode()).isEqualTo(401);
	}

	@Test
	void 메인_페이지는_14일치_작업_기록_수와_사람_수를_준다() throws Exception {
		Browser boss = signedIn("boss@garlic.test");
		create(boss, "home1");
		invite(boss, "home1", "kim@garlic.test", "member");
		JsonNode overview = boss.json(boss.get("/api/projects/home1/overview"));
		assertThat(overview.get("activity")).hasSize(14);
		assertThat(overview.get("people").asInt()).isEqualTo(1);
		assertThat(overview.get("invited").asInt()).isEqualTo(1);
		assertThat(overview.get("waiting").get("count").asInt()).isZero();
	}

}
