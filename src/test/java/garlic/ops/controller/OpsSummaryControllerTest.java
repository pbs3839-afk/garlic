package garlic.ops.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import javax.sql.DataSource;

import garlic.TestDb;
import garlic.TestItems;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = { "garlic.tokens=kim:test-token-kim:game|demo,lee:test-token-lee:game",
				"garlic.ops.admins=game/kim, nonsense" })
class OpsSummaryControllerTest {

	private static final Logger log = LoggerFactory.getLogger(OpsSummaryControllerTest.class);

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

	private final HttpClient http = HttpClient.newHttpClient();

	@BeforeEach
	void projects() {
		TestItems.twoProjects(this.jdbc, this.dataSource);
	}

	@Test
	void 서버를_맡은_사람의_토큰이면_요약을_준다() throws Exception {
		get("/healthz", null);
		log.error("시험 오류 secret@example.com 198.51.100.7", new IllegalStateException("값 secret-value"));

		HttpResponse<String> response = get("/p/game/ops/summary", "test-token-kim");

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.headers().firstValue("Cache-Control")).hasValue("no-store");
		assertThat(response.body()).contains("\"last_24h\"", "\"previous_24h\":null", "\"db\":\"ok\"", "\"server_errors_5xx\"")
			.contains("GET /healthz")
			.contains("\"logger\":\"OpsSummaryControllerTest\"", "\"exception\":\"IllegalStateException\"");
		assertThat(response.body()).doesNotContain("secret@example.com", "198.51.100.7", "secret-value", "시험 오류");
	}

	@Test
	void 다른_사람이나_다른_프로젝트에서는_없는_주소처럼_답한다() throws Exception {
		assertThat(get("/p/game/ops/summary", "test-token-lee").statusCode()).isEqualTo(404);
		assertThat(get("/p/demo/ops/summary", "test-token-kim").statusCode()).isEqualTo(404);
		assertThat(get("/p/game/ops/summary", null).statusCode()).isEqualTo(401);
	}

	private HttpResponse<String> get(String path, String token) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + path)).GET();
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return this.http.send(request.build(), HttpResponse.BodyHandlers.ofString());
	}

}
