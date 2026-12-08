package garlic.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import garlic.McpTestClient;
import garlic.TestDb;
import garlic.TestTeam;
import garlic.login.controller.Browser;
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

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = { "garlic.login.fake=true", "garlic.auth.limit.max-failures=0" })
class TokenFilterTest {

	private static final String OLD_OWNER = "test-owner-boss";

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	private final HttpClient http = HttpClient.newHttpClient();

	private final JsonMapper json = JsonMapper.builder().build();

	@Test
	void 옛_승인_주소는_로그인_세션으로도_옛_사람용_토큰으로도_열리지_않는다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "oldadmin1");
		oldToken("oldadmin1", "boss", "owner", OLD_OWNER);
		List<String> reads = List.of("/session", "/reviews", "/items", "/logs", "/claims", "/members");

		for (Browser person : List.of(team.boss(), team.han(), team.kim())) {
			for (String read : reads) {
				HttpResponse<String> response = person.get("/p/oldadmin1/admin/api" + read);
				assertThat(error(response, 401)).as(read).isEqualTo("token_missing");
			}
			assertThat(error(person.post("/p/oldadmin1/admin/api/items/1/approve", Map.of("updatedAt", 1)), 401))
				.isEqualTo("token_missing");
			assertThat(error(person.post("/p/oldadmin1/admin/api/claims/1/release", null), 401))
				.isEqualTo("token_missing");
		}
		for (String read : reads) {
			assertThat(error(send("GET", "/p/oldadmin1/admin/api" + read, OLD_OWNER), 401)).as(read)
				.isEqualTo("token_invalid");
		}
		assertThat(new McpTestClient(this.port).post("oldadmin1", OLD_OWNER, null, McpTestClient.INITIALIZE).statusCode())
			.isEqualTo(401);
	}

	@Test
	void 에이전트용_토큰으로_옛_승인_주소를_불러도_없는_주소다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "oldadmin2");
		HttpResponse<String> issued = team.kim().post("/api/projects/oldadmin2/agent-tokens", Map.of("label", "시험 노트북"));
		assertThat(issued.statusCode()).as(issued.body()).isEqualTo(200);
		String agent = team.kim().json(issued).get("token").asString();

		HttpResponse<String> session = send("GET", "/p/oldadmin2/admin/api/session", agent);
		HttpResponse<String> members = send("GET", "/p/oldadmin2/admin/api/members", agent);

		assertThat(session.statusCode()).isEqualTo(404);
		assertThat(members.statusCode()).isEqualTo(404);
		assertThat(session.body()).doesNotContain("\"owner\"").doesNotContain("\"roles\"");
		assertThat(members.body()).doesNotContain("\"items\"").doesNotContain("boss");
	}

	@Test
	void 주소를_비틀어도_토큰_확인을_건너뛰지_못한다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "twist1");
		HttpResponse<String> issued = team.kim().post("/api/projects/twist1/agent-tokens", Map.of("label", "시험 노트북"));
		String agent = team.kim().json(issued).get("token").asString();

		for (String address : List.of("/p/twist1;x/claims/news", "/p/twist1/claims;x/news", "//p/twist1/claims/news",
				"/p/twist1//claims/news", "/p/twist1/claims/%2e%2e/claims/news", "/p/twist1/claims/..%2Fclaims/news",
				"/p/twist1/claims/./news")) {
			for (String token : new String[] { agent, null }) {
				HttpResponse<String> response = send("POST", address, token);
				assertThat(response.statusCode()).as(address).isIn(400, 404);
			}
		}
		assertThat(error(send("POST", "/p/twist1;x/claims/news", agent), 400)).isEqualTo("bad_path");
		assertThat(error(send("POST", "/p/TWIST1/claims/news", agent), 404)).isEqualTo("bad_project_key");
		assertThat(error(send("POST", "/p/twist1/claims/news", "x".repeat(5000)), 401)).isEqualTo("token_invalid");
		HttpResponse<String> missing = send("POST", "/p/twist1/claims/news", null);
		assertThat(error(missing, 401)).isEqualTo("token_missing");
		assertThat(missing.headers().firstValue("WWW-Authenticate")).hasValueSatisfying(
				value -> assertThat(value).contains("resource_metadata="));
	}

	@Test
	void 모든_응답에_보안_헤더가_붙고_프로젝트_아래의_답은_저장하지_않게_한다() throws Exception {
		List<HttpResponse<String>> project = List.of(send("GET", "/p/game/mcp", null),
				send("POST", "/p/game/claims/check", "wrong"), send("GET", "/p/game/admin/api/session", null));
		List<HttpResponse<String>> all = List.of(project.get(0), project.get(1), project.get(2),
				send("GET", "/admin-app/missing.js", null));

		for (HttpResponse<String> response : all) {
			String where = response.uri() + " " + response.statusCode();
			assertThat(response.headers().firstValue("Content-Security-Policy")).as(where)
				.hasValueSatisfying(policy -> assertThat(policy).contains("default-src 'self'")
					.contains("frame-ancestors 'none'")
					.doesNotContain("unsafe-inline"));
			assertThat(response.headers().firstValue("X-Frame-Options")).as(where).hasValue("DENY");
			assertThat(response.headers().firstValue("X-Content-Type-Options")).as(where).hasValue("nosniff");
			assertThat(response.headers().firstValue("Referrer-Policy")).as(where).hasValue("no-referrer");
			assertThat(response.headers().firstValue("Cross-Origin-Opener-Policy")).as(where).hasValue("same-origin");
			assertThat(response.headers().firstValue("Cross-Origin-Resource-Policy")).as(where).hasValue("same-origin");
			assertThat(response.headers().firstValue("Permissions-Policy")).as(where)
				.hasValue("camera=(), microphone=(), geolocation=()");
			assertThat(response.headers().firstValue("Strict-Transport-Security")).as(where).isEmpty();
		}
		for (HttpResponse<String> response : project) {
			assertThat(response.headers().allValues("Cache-Control")).as(response.uri().toString())
				.containsExactly("no-store");
		}
		assertThat(all.get(3).statusCode()).isEqualTo(404);
	}

	private void oldToken(String project, String name, String kind, String token) {
		this.jdbc.update("INSERT INTO members(project,name,kind,token_hash,created_by,created_at) VALUES (?,?,?,?,'server',?)",
				project, name, kind, Tokens.hash(token), System.currentTimeMillis());
	}

	private HttpResponse<String> send(String method, String path, String token) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + path))
			.header("Content-Type", "application/json")
			.method(method, method.equals("GET") ? HttpRequest.BodyPublishers.noBody()
					: HttpRequest.BodyPublishers.ofString("{}", StandardCharsets.UTF_8));
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return this.http.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
	}

	private String error(HttpResponse<String> response, int status) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		JsonNode body = this.json.readTree(response.body());
		assertThat(body.get("message").asString()).isNotBlank();
		return body.get("error").asString();
	}

}
