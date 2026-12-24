package garlic.agentlogin.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import garlic.McpTestClient;
import garlic.TestDb;
import garlic.agentlogin.service.CimdClients;
import garlic.agentlogin.service.CimdFetcher;
import garlic.agentlogin.service.OAuthRules;
import garlic.auth.Tokens;
import garlic.login.controller.Browser;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = { "garlic.login.fake=true", "garlic.auth.limit.max-failures=3", "garlic.agent-login.register-per-hour=2",
				"garlic.agent-login.shared-register-per-hour=4", "garlic.agent-login.rotation-grace=0s",
				"server.tomcat.remoteip.remote-ip-header=X-Forwarded-For" })
class CimdLoginFlowTest {

	private static final String REDIRECT = AgentSteps.REDIRECT;

	private static final String CLAUDE = "160.79.104.10";

	private static final String OTHER_CLAUDE = "160.79.111.250";

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	static final class Documents implements CimdFetcher {

		final Map<String, String> bodies = new ConcurrentHashMap<>();

		final AtomicInteger calls = new AtomicInteger();

		@Override
		public String fetch(URI uri) throws IOException {
			this.calls.incrementAndGet();
			String body = this.bodies.get(uri.toString());
			if (body == null) {
				throw new IOException("없음");
			}
			return body;
		}

	}

	@TestConfiguration
	static class Fetchers {

		@Bean
		@Primary
		Documents documents() {
			return new Documents();
		}

	}

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private Documents documents;

	@Autowired
	private JdbcTemplate jdbc;

	private final JsonMapper json = JsonMapper.builder().build();

	private AgentSteps steps;

	private AgentSteps steps() {
		if (this.steps == null) {
			this.steps = new AgentSteps(this.port);
		}
		return this.steps;
	}

	private String document(String url, String name, List<String> redirects) {
		return this.json.writeValueAsString(Map.of("client_id", url, "client_name", name, "redirect_uris", redirects,
				"grant_types", List.of("authorization_code", "refresh_token"), "response_types", List.of("code"),
				"token_endpoint_auth_method", "none"));
	}

	private AgentSteps.Agent agent(String clientId) {
		String verifier = Tokens.random() + Tokens.random();
		String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(Tokens.sha256(verifier));
		return new AgentSteps.Agent(clientId, verifier, challenge);
	}

	private HttpResponse<String> token(Map<String, String> fields, String from) throws Exception {
		return steps().send(HttpRequest.newBuilder(URI.create(steps().base() + "/oauth/token"))
			.header("Content-Type", "application/x-www-form-urlencoded")
			.header("X-Forwarded-For", from)
			.POST(HttpRequest.BodyPublishers.ofString(AgentSteps.form(fields))));
	}

	private HttpResponse<String> mcp(String project, String access, String from) throws Exception {
		return steps().send(HttpRequest.newBuilder(URI.create(steps().base() + "/p/" + project + "/mcp"))
			.header("Content-Type", "application/json")
			.header("Accept", "application/json, text/event-stream")
			.header("Authorization", "Bearer " + access)
			.header("X-Forwarded-For", from)
			.POST(HttpRequest.BodyPublishers.ofString(McpTestClient.INITIALIZE)));
	}

	private HttpResponse<String> register(String from) throws Exception {
		return steps().send(HttpRequest.newBuilder(URI.create(steps().base() + "/oauth/register"))
			.header("Content-Type", "application/json")
			.header("X-Forwarded-For", from)
			.POST(HttpRequest.BodyPublishers.ofString(this.json.writeValueAsString(
					Map.of("client_name", "Claude", "redirect_uris", List.of(REDIRECT))))));
	}

	@Test
	void 메타데이터는_CIMD를_받는다고_알린다() throws Exception {
		JsonNode meta = steps().read(steps().get("/.well-known/oauth-authorization-server"));
		assertThat(meta.get("client_id_metadata_document_supported").asBoolean()).isTrue();
		assertThat(meta.get("token_endpoint_auth_methods_supported").toString()).contains("none");
	}

	@Test
	void 주소로_밝힌_프로그램은_문서를_읽어_등록_없이_로그인하고_갱신까지_한다() throws Exception {
		String url = "https://client.example/oauth/garlic-meta.json";
		this.documents.bodies.put(url, document(url, "문서 속 프로그램", List.of(REDIRECT)));
		Browser boss = steps().boss("cimd1");
		AgentSteps.Agent agent = agent(url);

		String started = Browser.location(boss.get(steps().authorizeUrl(agent, "cimd1", "mcp")));
		String id = Browser.query(steps().base() + started).get("request");
		assertThat(boss.json(boss.get("/api/agent-login/requests/" + id)).get("clientName").asString()).isEqualTo("문서 속 프로그램");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM agent_clients WHERE client_id = ?", Long.class,
				CimdClients.internalId(url))).as("사람이 붙이기 전에는 등록 줄을 남기지 않는다").isZero();
		String redirectTo = boss.json(boss.post("/api/agent-login/requests/" + id + "/approve", null)).get("redirectTo").asString();

		HttpResponse<String> got = token(Map.of("grant_type", "authorization_code", "code",
				Browser.query(redirectTo).get("code"), "redirect_uri", REDIRECT, "client_id", url, "code_verifier",
				agent.verifier(), "resource", steps().resource("cimd1")), CLAUDE);
		assertThat(got.statusCode()).as(got.body()).isEqualTo(200);
		JsonNode tokens = steps().read(got);
		assertThat(steps().mcp("cimd1", tokens.get("access_token").asString())).isEqualTo(200);

		HttpResponse<String> refreshed = token(Map.of("grant_type", "refresh_token", "refresh_token",
				tokens.get("refresh_token").asString(), "client_id", url, "resource", steps().resource("cimd1")), CLAUDE);
		assertThat(refreshed.statusCode()).as(refreshed.body()).isEqualTo(200);

		assertThat(this.jdbc.queryForObject("SELECT name FROM agent_clients WHERE client_id = ?", String.class,
				CimdClients.internalId(url))).isEqualTo("문서 속 프로그램");
		int calls = this.documents.calls.get();
		Browser.location(boss.get(steps().authorizeUrl(agent, "cimd1", "mcp")));
		assertThat(this.documents.calls.get()).isEqualTo(calls);

		String access = steps().read(refreshed).get("access_token").asString();
		HttpResponse<String> revoked = steps().send(HttpRequest.newBuilder(URI.create(steps().base() + "/oauth/revoke"))
			.header("Content-Type", "application/x-www-form-urlencoded")
			.header("X-Forwarded-For", CLAUDE)
			.POST(HttpRequest.BodyPublishers.ofString(AgentSteps.form(Map.of("token", access, "client_id", url)))));
		assertThat(revoked.statusCode()).as(revoked.body()).isEqualTo(200);
		assertThat(steps().mcp("cimd1", access)).isEqualTo(401);
	}

	@Test
	void 서른_날_넘게_아무도_쓰지_않은_프로그램도_사람이_다시_붙이면_토큰을_받는다() throws Exception {
		String url = "https://client.example/oauth/idle.json";
		this.documents.bodies.put(url, document(url, "오래 쉰 프로그램", List.of(REDIRECT)));
		Browser boss = steps().boss("cimd5");
		steps().approve(boss, agent(url), "cimd5", "mcp");
		this.jdbc.update("UPDATE agent_clients SET created_at = created_at - ?, last_used_at = last_used_at - ? WHERE client_id = ?",
				OAuthRules.CLIENT_IDLE + 1, OAuthRules.CLIENT_IDLE + 1, CimdClients.internalId(url));

		AgentSteps.Agent agent = agent(url);
		String redirectTo = steps().approve(boss, agent, "cimd5", "mcp");
		HttpResponse<String> got = token(Map.of("grant_type", "authorization_code", "code",
				Browser.query(redirectTo).get("code"), "redirect_uri", REDIRECT, "client_id", url, "code_verifier",
				agent.verifier(), "resource", steps().resource("cimd5")), CLAUDE);
		assertThat(got.statusCode()).as(got.body()).isEqualTo(200);
	}

	@Test
	void 문서가_틀리면_동의_화면으로_보내지_않고_이유를_보인다() throws Exception {
		String url = "https://client.example/oauth/wrong.json";
		this.documents.bodies.put(url, document("https://client.example/oauth/other.json", "틀린 문서", List.of(REDIRECT)));
		String outside = "https://client.example/oauth/outside.json";
		this.documents.bodies.put(outside, document(outside, "밖으로 보내는 문서", List.of("https://evil.example/callback")));
		Browser boss = steps().boss("cimd2");

		HttpResponse<String> wrong = boss.get(steps().authorizeUrl(agent(url), "cimd2", "mcp"));
		assertThat(wrong.statusCode()).isEqualTo(400);
		assertThat(wrong.body()).contains("client_id가 문서 주소와 달라요");

		HttpResponse<String> redirect = boss.get(steps().authorizeUrl(agent(outside), "cimd2", "mcp"));
		assertThat(redirect.statusCode()).isEqualTo(400);
		assertThat(redirect.body()).contains("돌아갈 주소 가운데 받을 수 있는 것이 없어요");

		HttpResponse<String> local = boss.get(steps().authorizeUrl(agent("https://127.0.0.1/meta.json"), "cimd2", "mcp"));
		assertThat(local.statusCode()).isEqualTo(400);
		assertThat(local.body()).contains("정해진 모양이 아니에요");

		HttpResponse<String> stored = boss.get(steps().authorizeUrl(agent(CimdClients.internalId(url)), "cimd2", "mcp"));
		assertThat(stored.statusCode()).isEqualTo(400);
		assertThat(stored.body()).contains("모르는 프로그램이에요");
	}

	@Test
	void Claude_주소_범위에서는_틀린_토큰을_세지_않아_같은_프로그램을_쓰는_사람이_막히지_않는다() throws Exception {
		String good = "https://client.example/oauth/good.json";
		this.documents.bodies.put(good, document(good, "멀쩡한 프로그램", List.of(REDIRECT)));
		Browser boss = steps().boss("cimd3");
		AgentSteps.Agent agent = agent(good);
		String redirectTo = steps().approve(boss, agent, "cimd3", "mcp");

		for (int i = 0; i < 6; i++) {
			HttpResponse<String> wrong = token(Map.of("grant_type", "authorization_code", "code", "wrong-code-" + i,
					"redirect_uri", REDIRECT, "client_id", good, "code_verifier", agent.verifier(), "resource",
					steps().resource("cimd3")), i % 2 == 0 ? CLAUDE : OTHER_CLAUDE);
			assertThat(steps().error(wrong, 400)).isEqualTo("invalid_grant");
		}
		for (int i = 0; i < 6; i++) {
			HttpResponse<String> unknown = token(Map.of("grant_type", "authorization_code", "code", "wrong-code-" + i,
					"redirect_uri", REDIRECT, "client_id", "test-client-unknown-00000001", "code_verifier",
					agent.verifier(), "resource", steps().resource("cimd3")), CLAUDE);
			assertThat(steps().error(unknown, 401)).isEqualTo("invalid_client");
		}

		HttpResponse<String> got = token(Map.of("grant_type", "authorization_code", "code",
				Browser.query(redirectTo).get("code"), "redirect_uri", REDIRECT, "client_id", good, "code_verifier",
				agent.verifier(), "resource", steps().resource("cimd3")), CLAUDE);
		assertThat(got.statusCode()).as(got.body()).isEqualTo(200);
		String access = steps().read(got).get("access_token").asString();

		for (int i = 0; i < 5; i++) {
			assertThat(mcp("cimd3", OAuthRules.ACCESS_PREFIX + "wrong-" + i, CLAUDE).statusCode()).isEqualTo(401);
			assertThat(mcp("cimd3", "garlic_m_wrong-" + i, CLAUDE).statusCode()).isEqualTo(401);
		}
		assertThat(mcp("cimd3", access, CLAUDE).statusCode()).isEqualTo(200);
		for (int i = 0; i < 3; i++) {
			assertThat(mcp("cimd3", OAuthRules.ACCESS_PREFIX + "wrong-" + i, "198.51.100.30").statusCode()).isEqualTo(401);
		}
		assertThat(mcp("cimd3", access, "198.51.100.30").statusCode()).isEqualTo(429);
	}

	@Test
	void Claude_주소_범위에서_틀린_갱신_토큰은_주소를_막지_않고_다른_프로그램이_낸_갱신_토큰은_그_연결만_끊는다() throws Exception {
		String url = "https://client.example/oauth/refresh.json";
		this.documents.bodies.put(url, document(url, "갱신하는 프로그램", List.of(REDIRECT)));
		String other = "https://client.example/oauth/refresh-other.json";
		this.documents.bodies.put(other, document(other, "다른 프로그램", List.of(REDIRECT)));
		Browser boss = steps().boss("cimd4");
		steps().approve(boss, agent(other), "cimd4", "mcp");
		AgentSteps.Agent agent = agent(url);
		String redirectTo = steps().approve(boss, agent, "cimd4", "mcp");
		JsonNode tokens = steps().read(token(Map.of("grant_type", "authorization_code", "code",
				Browser.query(redirectTo).get("code"), "redirect_uri", REDIRECT, "client_id", url, "code_verifier",
				agent.verifier(), "resource", steps().resource("cimd4")), CLAUDE));

		for (int i = 0; i < 4; i++) {
			HttpResponse<String> wrong = token(Map.of("grant_type", "refresh_token", "refresh_token", OAuthRules.REFRESH_PREFIX + "wrong-" + i,
					"client_id", url, "resource", steps().resource("cimd4")), CLAUDE);
			assertThat(steps().error(wrong, 400)).isEqualTo("invalid_grant");
		}

		HttpResponse<String> stolen = token(Map.of("grant_type", "refresh_token", "refresh_token",
				tokens.get("refresh_token").asString(), "client_id", other, "resource", steps().resource("cimd4")), CLAUDE);
		assertThat(steps().error(stolen, 400)).isEqualTo("invalid_grant");
		assertThat(steps().mcp("cimd4", tokens.get("access_token").asString())).isEqualTo(401);
		assertThat(this.jdbc.queryForObject("SELECT revoke_reason FROM agent_logins WHERE client_id = ?", String.class,
				CimdClients.internalId(url))).isEqualTo("reuse");
	}

	@Test
	void Claude_주소_범위의_동적_등록은_범위_전체를_한_곳으로_세고_한도가_따로다() throws Exception {
		for (int i = 0; i < 4; i++) {
			assertThat(register(i % 2 == 0 ? CLAUDE : OTHER_CLAUDE).statusCode()).isEqualTo(201);
		}
		assertThat(register(CLAUDE).statusCode()).isEqualTo(429);

		assertThat(register("198.51.100.20").statusCode()).isEqualTo(201);
		assertThat(register("198.51.100.20").statusCode()).isEqualTo(201);
		assertThat(register("198.51.100.20").statusCode()).isEqualTo(429);
	}

}
