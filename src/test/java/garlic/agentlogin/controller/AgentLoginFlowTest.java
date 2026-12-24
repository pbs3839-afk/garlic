package garlic.agentlogin.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import garlic.McpTestClient;
import garlic.TestDb;
import garlic.agentlogin.service.OAuthRules;
import garlic.auth.Tokens;
import garlic.login.controller.Browser;
import garlic.member.entity.SeatRole;
import garlic.member.repository.SeatRepository;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = { "garlic.login.fake=true", "garlic.auth.limit.max-failures=0", "garlic.agent-login.register-per-hour=100", "garlic.agent-login.rotation-grace=0s" })
class AgentLoginFlowTest {

	private static final String REDIRECT = AgentSteps.REDIRECT;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private SeatRepository people;

	@Autowired
	private TransactionTemplate transaction;

	private AgentSteps steps;

	private AgentSteps steps() {
		if (this.steps == null) {
			this.steps = new AgentSteps(this.port);
		}
		return this.steps;
	}

	private String base() {
		return steps().base();
	}

	private String resource(String project) {
		return steps().resource(project);
	}

	private Browser boss(String project) throws Exception {
		return steps().boss(project);
	}

	private Browser member(Browser owner, String project, String email) throws Exception {
		return steps().member(owner, project, email);
	}

	private record Agent(String clientId, String verifier, String challenge) {

		static Agent of(AgentSteps.Agent a) {
			return new Agent(a.clientId(), a.verifier(), a.challenge());
		}

		AgentSteps.Agent raw() {
			return new AgentSteps.Agent(this.clientId, this.verifier, this.challenge);
		}

	}

	private Agent register() throws Exception {
		return Agent.of(steps().register());
	}

	private String authorizeUrl(Agent agent, String project, String scope) {
		return steps().authorizeUrl(agent.raw(), project, scope);
	}

	private String approve(Browser person, Agent agent, String project, String scope) throws Exception {
		return steps().approve(person, agent.raw(), project, scope);
	}

	private JsonNode exchange(Agent agent, String redirectTo) throws Exception {
		return steps().exchange(agent.raw(), redirectTo);
	}

	private HttpResponse<String> token(Map<String, String> fields) throws Exception {
		return steps().token(fields);
	}

	private HttpResponse<String> postJson(String path, Object body) throws Exception {
		return steps().postJson(path, body);
	}

	private HttpResponse<String> get(String path) throws Exception {
		return steps().get(path);
	}

	private HttpResponse<String> send(HttpRequest.Builder builder) throws Exception {
		return steps().send(builder);
	}

	private static String form(Map<String, String> fields) {
		return AgentSteps.form(fields);
	}

	private int mcp(String project, String token) throws Exception {
		return steps().mcp(project, token);
	}

	private String error(HttpResponse<String> response, int status) {
		return steps().error(response, status);
	}

	@Test
	void 처음부터_끝까지_로그인으로_붙고_도구를_부른다() throws Exception {
		Browser boss = boss("login1");

		HttpResponse<String> none = new McpTestClient(this.port).post("login1", null, null, McpTestClient.INITIALIZE);
		assertThat(none.statusCode()).isEqualTo(401);
		assertThat(none.headers().firstValue("WWW-Authenticate").orElseThrow())
			.contains("resource_metadata=\"" + base() + "/.well-known/oauth-protected-resource/p/login1/mcp\"")
			.contains("scope=\"mcp\"");

		JsonNode resource = steps().read(get("/.well-known/oauth-protected-resource/p/login1/mcp"));
		assertThat(resource.get("resource").asString()).isEqualTo(base() + "/p/login1/mcp");
		assertThat(resource.get("authorization_servers").get(0).asString()).isEqualTo(base());
		JsonNode server = steps().read(get("/.well-known/oauth-authorization-server"));
		assertThat(server.get("issuer").asString()).isEqualTo(base());
		assertThat(server.get("authorization_response_iss_parameter_supported").asBoolean()).isTrue();
		assertThat(server.get("code_challenge_methods_supported").get(0).asString()).isEqualTo("S256");
		assertThat(server.get("registration_endpoint").asString()).isEqualTo(base() + "/oauth/register");

		Agent agent = register();
		String started = Browser.location(boss.get(authorizeUrl(agent, "login1", "mcp")));
		String id = Browser.query(base() + started).get("request");
		JsonNode view = boss.json(boss.get("/api/agent-login/requests/" + id));
		assertThat(view.get("clientName").asString()).isEqualTo("Claude Code (garlic)");
		assertThat(view.get("redirectHost").asString()).isEqualTo("localhost:53682");
		assertThat(view.get("project").asString()).isEqualTo("login1");
		assertThat(view.get("name").asString()).isEqualTo("boss");
		assertThat(view.get("logins").asInt()).isZero();
		HttpResponse<String> approved = boss.post("/api/agent-login/requests/" + id + "/approve", null);
		String redirectTo = boss.json(approved).get("redirectTo").asString();
		assertThat(redirectTo).startsWith(REDIRECT + "?code=");
		assertThat(Browser.query(redirectTo)).containsEntry("state", "test-state-1").containsEntry("iss", base());
		JsonNode tokens = steps().exchange(agent.raw(), redirectTo, "login1");
		String access = tokens.get("access_token").asString();
		String refresh = tokens.get("refresh_token").asString();
		assertThat(access).startsWith("garlic_t_");
		assertThat(refresh).startsWith("garlic_r_");
		assertThat(tokens.get("token_type").asString()).isEqualTo("Bearer");
		assertThat(tokens.get("expires_in").asLong()).isEqualTo(3600);
		assertThat(tokens.get("scope").asString()).isEqualTo("mcp");

		McpTestClient client = new McpTestClient(this.port);
		String session = client.openSession("login1", access);
		McpTestClient.ToolResult brief = client.callTool("login1", access, session, "brief", Map.of("role", "backend"));
		assertThat(brief.isError()).as(brief.text()).isFalse();
		assertThat(brief.text()).contains("호출한 사람: boss");

		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM agent_logins WHERE access_hash = ? AND refresh_hash = ?",
				Integer.class, Tokens.hash(access), Tokens.hash(refresh))).isEqualTo(1);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM agent_logins WHERE access_hash = ? OR refresh_hash = ?",
				Integer.class, access, refresh)).isZero();

		HttpResponse<String> renewed = token(Map.of("grant_type", "refresh_token", "refresh_token", refresh,
				"client_id", agent.clientId(), "resource", base() + "/p/login1/mcp"));
		assertThat(renewed.statusCode()).as(renewed.body()).isEqualTo(200);
		String access2 = steps().read(renewed).get("access_token").asString();
		String refresh2 = steps().read(renewed).get("refresh_token").asString();
		assertThat(access2).isNotEqualTo(access);
		assertThat(refresh2).isNotEqualTo(refresh);
		assertThat(mcp("login1", access)).isEqualTo(401);
		assertThat(mcp("login1", access2)).isEqualTo(200);

		assertThat(error(token(Map.of("grant_type", "refresh_token", "refresh_token", refresh, "client_id",
				agent.clientId(), "resource", resource("login1"))), 400)).isEqualTo("invalid_grant");
		assertThat(mcp("login1", access2)).isEqualTo(401);
		assertThat(error(token(Map.of("grant_type", "refresh_token", "refresh_token", refresh2, "client_id",
				agent.clientId(), "resource", resource("login1"))), 400)).isEqualTo("invalid_grant");
		assertThat(this.jdbc.queryForObject("SELECT revoke_reason FROM agent_logins WHERE refresh_hash = ?", String.class,
				Tokens.hash(refresh2))).isEqualTo("reuse");
	}

	private HttpResponse<String> refresh(Agent agent, String project, String refresh) throws Exception {
		return token(Map.of("grant_type", "refresh_token", "refresh_token", refresh, "client_id", agent.clientId(),
				"resource", resource(project)));
	}

	/** 갱신 토큰을 두 번 바꾸고, 그때까지 받은 갱신 토큰과 마지막 접근 토큰을 준다. */
	private List<String> rotateTwice(Agent agent, String project, String first) throws Exception {
		JsonNode second = steps().read(refresh(agent, project, first));
		JsonNode third = steps().read(refresh(agent, project, second.get("refresh_token").asString()));
		String access = third.get("access_token").asString();
		assertThat(mcp(project, access)).isEqualTo(200);
		return List.of(first, second.get("refresh_token").asString(), third.get("refresh_token").asString(), access);
	}

	@Test
	void 몇_번_전의_갱신_토큰이_다시_와도_그_연결을_끊는다() throws Exception {
		Browser boss = boss("login16");
		for (int old = 0; old < 2; old++) {
			Agent agent = register();
			String first = steps().exchange(agent.raw(), approve(boss, agent, "login16", "mcp"), "login16").get("refresh_token").asString();
			List<String> tokens = rotateTwice(agent, "login16", first);

			assertThat(error(refresh(agent, "login16", tokens.get(old)), 400)).isEqualTo("invalid_grant");

			assertThat(mcp("login16", tokens.get(3))).as(old + "번째 토큰을 다시 냄").isEqualTo(401);
			assertThat(error(refresh(agent, "login16", tokens.get(2)), 400)).isEqualTo("invalid_grant");
			assertThat(this.jdbc.queryForObject("SELECT revoke_reason FROM agent_logins WHERE refresh_hash = ?", String.class,
					Tokens.hash(tokens.get(2)))).isEqualTo("reuse");
		}
	}

	@Test
	void 전에_바꿔_준_옛_모양의_갱신_토큰도_계속_되고_그때부터_다시_쓰기를_알아본다() throws Exception {
		Browser boss = boss("login17");
		Agent agent = register();
		String first = steps().exchange(agent.raw(), approve(boss, agent, "login17", "mcp"), "login17").get("refresh_token").asString();
		// 앞 판의 서버가 한 번 바꿔 준 연결. 지금 토큰에 점이 없고, 바로 전 토큰의 해시가 남아 있다.
		String older = "garlic_r_" + Tokens.random();
		String held = "garlic_r_" + Tokens.random();
		this.jdbc.update("UPDATE agent_logins SET refresh_hash = ?, prev_refresh_hash = ?, rotated_at = created_at WHERE refresh_hash = ?",
				Tokens.hash(held), Tokens.hash(older), Tokens.hash(first));

		List<String> tokens = rotateTwice(agent, "login17", held);

		assertThat(error(refresh(agent, "login17", held), 400)).isEqualTo("invalid_grant");
		assertThat(mcp("login17", tokens.get(3))).isEqualTo(401);
	}

	@Test
	void Cursor_클라우드_에이전트는_정해진_돌아갈_주소로_로그인한다() throws Exception {
		String cursor = "https://www.cursor.com/agents/mcp/oauth/callback";
		Browser boss = boss("login21");
		AgentSteps.Agent agent = steps().register(cursor);

		String started = Browser.location(boss.get(steps().authorizeUrl(agent, "login21", "mcp", cursor)));
		String id = Browser.query(base() + started).get("request");
		JsonNode view = boss.json(boss.get("/api/agent-login/requests/" + id));
		assertThat(view.get("redirectHost").asString()).isEqualTo("www.cursor.com");
		assertThat(view.get("redirectUri").asString()).isEqualTo(cursor);
		assertThat(view.get("hostedService").asString()).isEqualTo("cursor");
		assertThat(view.get("needsStart").asBoolean()).isTrue();
		assertThat(boss.post("/api/projects/login21/agent-logins/hosted-start/other", null).statusCode()).isEqualTo(404);
		assertThat(error(boss.post("/api/agent-login/requests/" + id + "/approve", null), 403))
			.isEqualTo("hosted_not_started");
		assertThat(boss.post("/api/projects/login21-none/agent-logins/hosted-start/cursor", null).statusCode()).isEqualTo(404);

		HttpResponse<String> start = boss.post("/api/projects/login21/agent-logins/hosted-start/cursor", null);
		assertThat(start.statusCode()).as(start.body()).isEqualTo(200);
		assertThat(boss.json(start).get("expiresAt").asLong()).isGreaterThan(System.currentTimeMillis());
		assertThat(boss.json(boss.get("/api/agent-login/requests/" + id)).get("needsStart").asBoolean()).isTrue();
		assertThat(error(boss.post("/api/agent-login/requests/" + id + "/approve", null), 403))
			.isEqualTo("hosted_not_started");

		AgentSteps.Agent local = steps().register();
		String localId = Browser.query(base() + Browser.location(boss.get(steps().authorizeUrl(local, "login21", "mcp"))))
			.get("request");
		assertThat(boss.post("/api/agent-login/requests/" + localId + "/approve", null).statusCode()).isEqualTo(200);

		String fresh = Browser.query(base() + Browser.location(boss.get(steps().authorizeUrl(agent, "login21", "mcp", cursor))))
			.get("request");
		assertThat(boss.json(boss.get("/api/agent-login/requests/" + fresh)).get("needsStart").asBoolean()).isFalse();
		String redirectTo = boss.json(boss.post("/api/agent-login/requests/" + fresh + "/approve", null))
			.get("redirectTo")
			.asString();
		assertThat(redirectTo).startsWith(cursor + "?code=");

		String again = Browser.query(base() + Browser.location(boss.get(steps().authorizeUrl(agent, "login21", "mcp", cursor))))
			.get("request");
		assertThat(boss.json(boss.get("/api/agent-login/requests/" + again)).get("needsStart").asBoolean()).isTrue();
		assertThat(error(boss.post("/api/agent-login/requests/" + again + "/approve", null), 403))
			.isEqualTo("hosted_not_started");
		assertThat(boss.get("/api/agent-login/requests/" + again).statusCode()).isEqualTo(200);

		HttpResponse<String> got = token(Map.of("grant_type", "authorization_code", "code",
				Browser.query(redirectTo).get("code"), "redirect_uri", cursor, "client_id", agent.clientId(),
				"code_verifier", agent.verifier(), "resource", resource("login21")));
		assertThat(got.statusCode()).as(got.body()).isEqualTo(200);
		assertThat(mcp("login21", steps().read(got).get("access_token").asString())).isEqualTo(200);

		for (String uri : List.of(cursor + "/x", cursor + "?next=x", "http://www.cursor.com/agents/mcp/oauth/callback",
				"https://cursor.com/agents/mcp/oauth/callback", "https://www.cursor.com.evil.example/agents/mcp/oauth/callback")) {
			assertThat(error(postJson("/oauth/register", Map.of("client_name", "x", "redirect_uris", List.of(uri))), 400))
				.as(uri)
				.isEqualTo("invalid_redirect_uri");
		}
	}

	@Test
	void Claude_커넥터는_Claude_연결_시작을_누른_뒤에_시작한_로그인만_claude_ai로_돌아간다() throws Exception {
		String claude = "https://claude.ai/api/mcp/auth_callback";
		Browser boss = boss("login22");
		AgentSteps.Agent agent = steps().register(claude);
		assertThat(boss.post("/api/projects/login22/agent-logins/hosted-start/cursor", null).statusCode()).isEqualTo(200);

		String id = Browser.query(base() + Browser.location(boss.get(steps().authorizeUrl(agent, "login22", "mcp", claude))))
			.get("request");
		JsonNode view = boss.json(boss.get("/api/agent-login/requests/" + id));
		assertThat(view.get("redirectHost").asString()).isEqualTo("claude.ai");
		assertThat(view.get("hostedService").asString()).isEqualTo("claude");
		assertThat(view.get("needsStart").asBoolean()).isTrue();
		assertThat(error(boss.post("/api/agent-login/requests/" + id + "/approve", null), 403)).isEqualTo("hosted_not_started");

		HttpResponse<String> start = boss.post("/api/projects/login22/agent-logins/hosted-start/claude", null);
		assertThat(boss.json(start).get("service").asString()).isEqualTo("claude");
		String fresh = Browser.query(base() + Browser.location(boss.get(steps().authorizeUrl(agent, "login22", "mcp", claude))))
			.get("request");
		String redirectTo = boss.json(boss.post("/api/agent-login/requests/" + fresh + "/approve", null))
			.get("redirectTo")
			.asString();
		assertThat(redirectTo).startsWith(claude + "?code=");

		HttpResponse<String> got = token(Map.of("grant_type", "authorization_code", "code",
				Browser.query(redirectTo).get("code"), "redirect_uri", claude, "client_id", agent.clientId(),
				"code_verifier", agent.verifier(), "resource", resource("login22")));
		assertThat(got.statusCode()).as(got.body()).isEqualTo(200);
		assertThat(mcp("login22", steps().read(got).get("access_token").asString())).isEqualTo(200);
	}

	@Test
	void 모르는_프로그램이나_등록하지_않은_돌아갈_주소로는_돌려보내지_않는다() throws Exception {
		Browser boss = boss("login2");
		Agent agent = register();

		HttpResponse<String> unknown = boss.get(authorizeUrl(new Agent("test-client-unknown-00000001", agent.verifier(),
				agent.challenge()), "login2", "mcp"));
		assertThat(unknown.statusCode()).isEqualTo(400);
		assertThat(unknown.headers().firstValue("Location")).isEmpty();

		HttpResponse<String> evil = boss.get(authorizeUrl(agent, "login2", "mcp")
			.replace(URLEncoder.encode(REDIRECT, StandardCharsets.UTF_8),
					URLEncoder.encode("https://evil.example/callback", StandardCharsets.UTF_8)));
		assertThat(evil.statusCode()).isEqualTo(400);
		assertThat(evil.headers().firstValue("Location")).isEmpty();
		assertThat(evil.body()).contains("돌아갈 주소가 틀렸어요");

		HttpResponse<String> otherPort = boss.get(authorizeUrl(agent, "login2", "mcp")
			.replace(URLEncoder.encode(REDIRECT, StandardCharsets.UTF_8),
					URLEncoder.encode("http://localhost:61000/callback", StandardCharsets.UTF_8)));
		assertThat(otherPort.statusCode()).isEqualTo(302);
		assertThat(Browser.location(otherPort)).startsWith("/connect-agent?request=");

		for (String uri : List.of("https://evil.example/cb", "http://localhost.evil.example/cb",
				"http://localhost@evil.example/cb", "http://localhost/cb#x", "http://localhost/cb?next=x",
				"javascript:alert(1)")) {
			assertThat(error(postJson("/oauth/register", Map.of("client_name", "x", "redirect_uris", List.of(uri))), 400))
				.as(uri)
				.isEqualTo("invalid_redirect_uri");
		}
	}

	@Test
	void 받는_곳이_없거나_다른_서버거나_없는_프로젝트면_코드를_주지_않는다() throws Exception {
		Browser boss = boss("login3");
		Agent agent = register();
		String url = authorizeUrl(agent, "login3", "mcp");
		for (String resource : List.of("", "https://other.example/p/login3/mcp", base() + "/p/login3/admin")) {
			String changed = url.replace(URLEncoder.encode(base() + "/p/login3/mcp", StandardCharsets.UTF_8),
					URLEncoder.encode(resource, StandardCharsets.UTF_8));
			HttpResponse<String> back = boss.get(changed);
			assertThat(back.statusCode()).as(resource).isEqualTo(302);
			Map<String, String> query = Browser.query(Browser.location(back));
			assertThat(query.get("error")).as(resource).isEqualTo("invalid_target");
			assertThat(query.get("state")).isEqualTo("test-state-1");
			assertThat(query.get("iss")).as(resource).isEqualTo(base());
			assertThat(query).doesNotContainKey("code");
		}
		HttpResponse<String> nothing = boss.get(url.replace(URLEncoder.encode(base() + "/p/login3/mcp", StandardCharsets.UTF_8),
				URLEncoder.encode(base() + "/p/nothing/mcp", StandardCharsets.UTF_8)));
		assertThat(Browser.location(nothing)).startsWith("/connect-agent?request=");
		String nothingId = Browser.query(base() + Browser.location(nothing)).get("request");
		assertThat(error(boss.get("/api/agent-login/requests/" + nothingId), 403)).isEqualTo("not_member");

		HttpResponse<String> plain = boss.get(url.replace("code_challenge_method=S256", "code_challenge_method=plain"));
		assertThat(Browser.query(Browser.location(plain))).containsEntry("error", "invalid_request")
			.containsEntry("iss", base());
		HttpResponse<String> scope = boss.get(url.replace("scope=mcp", "scope=admin"));
		assertThat(Browser.query(Browser.location(scope))).containsEntry("error", "invalid_scope")
			.containsEntry("iss", base());
	}

	@Test
	void 코드는_PKCE와_프로그램이_맞아야_하고_두_번_쓰면_연결을_끊는다() throws Exception {
		Browser boss = boss("login4");
		Agent agent = register();
		Agent other = register();

		String wrongVerifier = approve(boss, agent, "login4", "mcp");
		assertThat(error(token(Map.of("grant_type", "authorization_code", "code", Browser.query(wrongVerifier).get("code"),
				"redirect_uri", REDIRECT, "client_id", agent.clientId(), "code_verifier", other.verifier(), "resource",
				resource("login4"))), 400))
			.isEqualTo("invalid_grant");

		String wrongClient = approve(boss, agent, "login4", "mcp");
		assertThat(error(token(Map.of("grant_type", "authorization_code", "code", Browser.query(wrongClient).get("code"),
				"redirect_uri", REDIRECT, "client_id", other.clientId(), "code_verifier", agent.verifier(), "resource",
				resource("login4"))), 400))
			.isEqualTo("invalid_grant");

		String twice = approve(boss, agent, "login4", "mcp");
		String access = exchange(agent, twice).get("access_token").asString();
		assertThat(mcp("login4", access)).isEqualTo(200);
		assertThat(error(token(Map.of("grant_type", "authorization_code", "code", Browser.query(twice).get("code"),
				"redirect_uri", REDIRECT, "client_id", agent.clientId(), "code_verifier", agent.verifier(), "resource",
				resource("login4"))), 400))
			.isEqualTo("invalid_grant");
		assertThat(mcp("login4", access)).isEqualTo(401);
	}

	@Test
	void 토큰은_로그인한_프로젝트에서만_통하고_자리를_잃으면_막힌다() throws Exception {
		Browser boss = boss("login5");
		boss("login5b");
		Browser kim = member(boss, "login5", "kim5@garlic.test");
		Agent agent = register();
		String access = exchange(agent, approve(kim, agent, "login5", "mcp")).get("access_token").asString();
		assertThat(mcp("login5", access)).isEqualTo(200);
		assertThat(mcp("login5b", access)).isEqualTo(401);

		HttpResponse<String> started = kim.get(authorizeUrl(agent, "login5b", "mcp"));
		String id = Browser.query(base() + Browser.location(started)).get("request");
		assertThat(error(kim.get("/api/agent-login/requests/" + id), 403)).isEqualTo("not_member");
		assertThat(error(kim.post("/api/agent-login/requests/" + id + "/approve", null), 403)).isEqualTo("not_member");

		long seat = this.jdbc.queryForObject("SELECT id FROM project_people WHERE project = 'login5' AND name = 'kim5'",
				Long.class);
		long now = System.currentTimeMillis();
		Integer left = this.transaction.execute(tx -> this.people.leave("login5", seat, "boss", now));
		assertThat(left).isEqualTo(1);
		assertThat(mcp("login5", access)).isEqualTo(401);
		assertThat(this.jdbc.queryForList("SELECT revoke_reason FROM agent_logins WHERE access_hash = ?", String.class,
				Tokens.hash(access))).containsExactly("seat_removed");
		Integer again = this.transaction.execute(tx -> this.people.leave("login5", seat, "boss", now + 1));
		assertThat(again).isZero();
		this.transaction.executeWithoutResult(tx -> this.people.setRole("login5", seat, SeatRole.MEMBER, "boss", now + 2));
		assertThat(mcp("login5", access)).isEqualTo(401);
	}

	@Test
	void 훅_전용_토큰은_경로_확인만_연다() throws Exception {
		Browser boss = boss("login6");
		Agent agent = register();
		String access = exchange(agent, approve(boss, agent, "login6", "claims")).get("access_token").asString();
		McpTestClient client = new McpTestClient(this.port);
		HttpResponse<String> check = client.postTo("/p/login6/claims/check", access,
				"{\"path\":\"src/main/App.java\",\"branch\":\"feat/x\"}");
		assertThat(check.statusCode()).as(check.body()).isEqualTo(200);
		HttpResponse<String> news = client.postTo("/p/login6/claims/news", access, "{}");
		assertThat(news.statusCode()).as(news.body()).isEqualTo(200);
		HttpResponse<String> tools = client.post("login6", access, null, McpTestClient.INITIALIZE);
		assertThat(tools.statusCode()).isEqualTo(403);
		assertThat(tools.headers().firstValue("WWW-Authenticate").orElseThrow()).contains("insufficient_scope");
	}

	@Test
	void 동의는_세션과_CSRF가_있어야_하고_한_번만_된다() throws Exception {
		Browser boss = boss("login7");
		Agent agent = register();
		String id = Browser.query(base() + Browser.location(boss.get(authorizeUrl(agent, "login7", "mcp"))))
			.get("request");
		assertThat(boss.postWith("/api/agent-login/requests/" + id + "/approve", null, base(), null).statusCode())
			.isEqualTo(403);
		assertThat(boss.postWith("/api/agent-login/requests/" + id + "/approve", null, "https://evil.example",
				boss.csrf).statusCode()).isEqualTo(403);
		Browser stranger = new Browser(this.port);
		assertThat(stranger.post("/api/agent-login/requests/" + id + "/approve", null).statusCode()).isEqualTo(401);

		HttpResponse<String> denied = boss.post("/api/agent-login/requests/" + id + "/deny", null);
		Map<String, String> query = Browser.query(boss.json(denied).get("redirectTo").asString());
		assertThat(query).containsEntry("error", "access_denied").containsEntry("iss", base()).doesNotContainKey("code");
		assertThat(error(boss.post("/api/agent-login/requests/" + id + "/approve", null), 404)).isEqualTo("not_found");
	}

	@Test
	void 남이_만든_동의_링크로는_붙이지_못하고_요청에는_돌아갈_주소가_다_보인다() throws Exception {
		Browser boss = boss("login12");
		Browser kim = member(boss, "login12", "kim12@garlic.test");
		Agent agent = register();
		String link = Browser.location(kim.get(authorizeUrl(agent, "login12", "mcp")));
		String id = Browser.query(base() + link).get("request");
		assertThat(error(boss.get("/api/agent-login/requests/" + id), 404)).isEqualTo("not_found");
		assertThat(error(boss.post("/api/agent-login/requests/" + id + "/approve", null), 404)).isEqualTo("not_found");
		assertThat(error(boss.post("/api/agent-login/requests/" + id + "/deny", null), 404)).isEqualTo("not_found");
		JsonNode view = kim.json(kim.get("/api/agent-login/requests/" + id));
		assertThat(view.get("redirectUri").asString()).isEqualTo(REDIRECT);
		assertThat(view.get("name").asString()).isEqualTo("kim12");
	}

	@Test
	void 프로그램이_적은_이름에서_보이지_않는_글자를_지운다() throws Exception {
		HttpResponse<String> made = postJson("/oauth/register",
				Map.of("client_name", "\u202EClaude\u200B Code\n", "redirect_uris", List.of(REDIRECT)));
		assertThat(made.statusCode()).isEqualTo(201);
		assertThat(steps().read(made).get("client_name").asString()).isEqualTo("Claude Code");
		HttpResponse<String> notJson = send(HttpRequest.newBuilder(URI.create(base() + "/oauth/register"))
			.header("Content-Type", "text/plain")
			.POST(HttpRequest.BodyPublishers.ofString("x")));
		assertThat(error(notJson, 400)).isEqualTo("invalid_client_metadata");
	}

	@Test
	void 연결은_열_개까지이고_화면에서_끊는다() throws Exception {
		Browser boss = boss("login8");
		Browser lee = member(boss, "login8", "lee8@garlic.test");
		Agent agent = register();
		String leeAccess = exchange(agent, approve(lee, agent, "login8", "mcp")).get("access_token").asString();
		for (int i = 0; i < OAuthRules.MAX_LOGINS; i++) {
			exchange(agent, approve(boss, agent, "login8", "mcp"));
		}
		String id = Browser.query(base() + Browser.location(boss.get(authorizeUrl(agent, "login8", "mcp"))))
			.get("request");
		assertThat(error(boss.post("/api/agent-login/requests/" + id + "/approve", null), 409))
			.isEqualTo("too_many_logins");

		JsonNode mine = lee.json(lee.get("/api/projects/login8/agent-logins"));
		assertThat(mine).hasSize(1);
		assertThat(mine.get(0).get("mine").asBoolean()).isTrue();
		assertThat(mine.get(0).get("clientName").asString()).isEqualTo("Claude Code (garlic)");
		JsonNode all = boss.json(boss.get("/api/projects/login8/agent-logins"));
		assertThat(all).hasSize(OAuthRules.MAX_LOGINS + 1);
		long bossLogin = 0;
		for (JsonNode row : all) {
			if (row.get("mine").asBoolean()) {
				bossLogin = row.get("id").asLong();
			}
		}
		assertThat(error(lee.post("/api/projects/login8/agent-logins/" + bossLogin + "/revoke", null), 403))
			.isEqualTo("not_yours");
		assertThat(new Browser(this.port).get("/api/projects/login8/agent-logins").statusCode()).isEqualTo(401);

		long leeLogin = mine.get(0).get("id").asLong();
		assertThat(boss.post("/api/projects/login8/agent-logins/" + leeLogin + "/revoke", null).statusCode())
			.isEqualTo(204);
		assertThat(mcp("login8", leeAccess)).isEqualTo(401);
		assertThat(lee.json(lee.get("/api/projects/login8/agent-logins"))).isEmpty();
	}

	@Test
	void 토큰_주소는_폼으로만_받고_비밀_값과_겹친_값을_받지_않는다() throws Exception {
		Browser boss = boss("login9");
		Agent agent = register();
		String redirectTo = approve(boss, agent, "login9", "mcp");
		String code = Browser.query(redirectTo).get("code");

		HttpResponse<String> query = send(HttpRequest.newBuilder(URI.create(base() + "/oauth/token?code=" + code))
			.header("Content-Type", "application/x-www-form-urlencoded")
			.POST(HttpRequest.BodyPublishers.ofString("grant_type=authorization_code")));
		assertThat(error(query, 400)).isEqualTo("invalid_request");
		HttpResponse<String> asJson = postJson("/oauth/token", Map.of("grant_type", "authorization_code"));
		assertThat(error(asJson, 400)).isEqualTo("invalid_request");
		HttpResponse<String> twice = send(HttpRequest.newBuilder(URI.create(base() + "/oauth/token"))
			.header("Content-Type", "application/x-www-form-urlencoded")
			.POST(HttpRequest.BodyPublishers.ofString("grant_type=authorization_code&code=a&code=b&client_id="
					+ agent.clientId())));
		assertThat(error(twice, 400)).isEqualTo("invalid_request");
		assertThat(error(token(Map.of("grant_type", "authorization_code", "client_id", agent.clientId(), "client_secret",
				"test-secret")), 401)).isEqualTo("invalid_client");
		assertThat(error(token(Map.of("grant_type", "password", "client_id", agent.clientId(), "resource",
				resource("login9"))), 400))
			.isEqualTo("unsupported_grant_type");

		JsonNode tokens = exchange(agent, redirectTo);
		HttpResponse<String> ok = token(Map.of("grant_type", "refresh_token", "refresh_token",
				tokens.get("refresh_token").asString(), "client_id", agent.clientId(), "resource", resource("login9")));
		assertThat(ok.statusCode()).as(ok.body()).isEqualTo(200);
		assertThat(ok.headers().firstValue("Cache-Control").orElseThrow()).contains("no-store");
	}

	@Test
	void 코드_교환과_갱신에는_묶인_프로젝트의_MCP_주소가_있어야_한다() throws Exception {
		Browser boss = boss("login14");
		boss("login14b");
		Agent agent = register();

		String noResource = approve(boss, agent, "login14", "mcp");
		assertThat(error(token(Map.of("grant_type", "authorization_code", "code", Browser.query(noResource).get("code"),
				"redirect_uri", REDIRECT, "client_id", agent.clientId(), "code_verifier", agent.verifier())), 400))
			.isEqualTo("invalid_request");
		String otherProject = approve(boss, agent, "login14", "mcp");
		assertThat(error(token(Map.of("grant_type", "authorization_code", "code",
				Browser.query(otherProject).get("code"), "redirect_uri", REDIRECT, "client_id", agent.clientId(),
				"code_verifier", agent.verifier(), "resource", resource("login14b"))), 400))
			.isEqualTo("invalid_target");
		assertThat(error(token(Map.of("grant_type", "authorization_code", "code",
				Browser.query(otherProject).get("code"), "redirect_uri", REDIRECT, "client_id", agent.clientId(),
				"code_verifier", agent.verifier(), "resource", resource("login14"))), 400))
			.isEqualTo("invalid_grant");

		JsonNode tokens = exchange(agent, approve(boss, agent, "login14", "mcp"));
		String refresh = tokens.get("refresh_token").asString();

		assertThat(error(token(Map.of("grant_type", "refresh_token", "refresh_token", refresh, "client_id",
				agent.clientId())), 400)).isEqualTo("invalid_request");
		assertThat(error(token(Map.of("grant_type", "refresh_token", "refresh_token", refresh, "client_id",
				agent.clientId(), "resource", resource("login14b"))), 400)).isEqualTo("invalid_grant");
		HttpResponse<String> ok = token(Map.of("grant_type", "refresh_token", "refresh_token", refresh, "client_id",
				agent.clientId(), "resource", resource("login14")));
		assertThat(ok.statusCode()).as(ok.body()).isEqualTo(200);
	}

	@Test
	void 프로그램이_로그아웃하면_토큰이_막힌다() throws Exception {
		Browser boss = boss("login10");
		Agent agent = register();
		Agent other = register();
		JsonNode tokens = exchange(agent, approve(boss, agent, "login10", "mcp"));
		String access = tokens.get("access_token").asString();

		HttpResponse<String> notMine = send(HttpRequest.newBuilder(URI.create(base() + "/oauth/revoke"))
			.header("Content-Type", "application/x-www-form-urlencoded")
			.POST(HttpRequest.BodyPublishers.ofString(form(Map.of("token", access, "client_id", other.clientId())))));
		assertThat(notMine.statusCode()).isEqualTo(200);
		assertThat(mcp("login10", access)).isEqualTo(200);

		HttpResponse<String> revoked = send(HttpRequest.newBuilder(URI.create(base() + "/oauth/revoke"))
			.header("Content-Type", "application/x-www-form-urlencoded")
			.POST(HttpRequest.BodyPublishers.ofString(form(Map.of("token", tokens.get("refresh_token").asString(),
					"client_id", agent.clientId())))));
		assertThat(revoked.statusCode()).isEqualTo(200);
		assertThat(mcp("login10", access)).isEqualTo(401);
	}

	@Test
	void 닫힌_프로젝트의_로그인은_막혔다가_되살리면_통하고_탈퇴하면_끊긴다() throws Exception {
		Browser boss = boss("login20");
		Browser kim = member(boss, "login20", "kim20@garlic.test");
		Agent agent = register();
		JsonNode tokens = exchange(agent, approve(kim, agent, "login20", "mcp"));
		String access = tokens.get("access_token").asString();
		assertThat(mcp("login20", access)).isEqualTo(200);

		assertThat(boss.post("/api/projects/login20/close", Map.of("typedKey", "login20")).statusCode()).isEqualTo(204);
		assertThat(mcp("login20", access)).isEqualTo(404);
		assertThat(error(token(Map.of("grant_type", "refresh_token", "refresh_token", tokens.get("refresh_token").asString(),
				"client_id", agent.clientId(), "resource", resource("login20"))), 400)).isEqualTo("invalid_grant");
		HttpResponse<String> started = kim.get(authorizeUrl(agent, "login20", "mcp"));
		String id = Browser.query(base() + Browser.location(started)).get("request");
		assertThat(error(kim.post("/api/agent-login/requests/" + id + "/approve", null), 403)).isEqualTo("not_member");

		assertThat(boss.post("/api/projects/login20/reopen", null).statusCode()).isEqualTo(200);
		assertThat(mcp("login20", access)).isEqualTo(200);

		assertThat(kim.post("/api/me/leave", null).statusCode()).isEqualTo(204);
		assertThat(mcp("login20", access)).isEqualTo(401);
		assertThat(this.jdbc.queryForList("SELECT revoke_reason FROM agent_logins WHERE access_hash = ?", String.class,
				Tokens.hash(access))).containsExactly("seat_removed");
	}

	@Test
	void 지금의_에이전트용_토큰도_그대로_통한다() throws Exception {
		Browser boss = boss("login11");
		HttpResponse<String> issued = boss.post("/api/projects/login11/agent-tokens", Map.of("label", "시험 노트북"));
		assertThat(issued.statusCode()).as(issued.body()).isEqualTo(200);
		String token = boss.json(issued).get("token").asString();
		assertThat(token).startsWith("garlic_m_");
		assertThat(mcp("login11", token)).isEqualTo(200);
		assertThat(mcp("login11", "garlic_t_" + Tokens.random())).isEqualTo(401);
	}

}
