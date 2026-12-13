package garlic.health;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import garlic.McpTestClient;
import garlic.TestDb;
import garlic.TestItems;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

// 서버 지표는 관리 포트에만 열리고, Nginx가 넘기는 서버 포트에서는 닿지 않는다.
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = "garlic.tokens=kim:test-token-kim:game|demo")
class MetricsPortTest {

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Value("${local.server.port}")
	private int port;

	@Value("${local.management.port}")
	private int managementPort;

	@Autowired
	private DataSource dataSource;

	@Autowired
	private JdbcTemplate jdbc;

	private final HttpClient http = HttpClient.newHttpClient();

	@Test
	void 관리_포트는_서버_포트와_다르다() {
		assertThat(this.managementPort).isPositive().isNotEqualTo(this.port);
	}

	@Test
	void 관리_포트에서_Prometheus_형식의_지표를_준다() throws Exception {
		get(this.port, "/healthz");

		HttpResponse<String> response = get(this.managementPort, "/actuator/prometheus");

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.body()).contains("jvm_memory_used_bytes")
			.contains("hikaricp_connections_active")
			.contains("http_server_requests_seconds_count")
			.contains("application=\"garlic\"")
			.contains("uri=\"/healthz\"");
	}

	// 알림 규칙(deploy/monitoring/rules.yml)과 대시보드가 MCP 주소를 uri=~".*/mcp"로 골라 오래 열린 연결을 뺀다.
	// 프로젝트 키는 지표에 들어가지 않고 주소의 모양만 들어간다.
	@Test
	void MCP_요청은_프로젝트_키_없이_주소의_모양으로_센다() throws Exception {
		TestItems.twoProjects(this.jdbc, this.dataSource);
		new McpTestClient(this.port).openSession("game", "test-token-kim");

		String body = get(this.managementPort, "/actuator/prometheus").body();

		assertThat(body).containsPattern("http_server_requests_seconds_count\\{[^}]*method=\"POST\"[^}]*uri=\"[^\"]*/mcp\"")
			.doesNotContain("uri=\"/p/game/mcp\"");
	}

	@Test
	void 관리_포트는_지표_말고_다른_것을_열지_않는다() throws Exception {
		for (String path : new String[] { "/actuator", "/actuator/health", "/actuator/env", "/actuator/heapdump",
				"/actuator/metrics", "/healthz" }) {
			assertThat(get(this.managementPort, path).statusCode()).as(path).isEqualTo(404);
		}
	}

	@Test
	void 서버_포트에서는_지표가_보이지_않는다() throws Exception {
		for (String path : new String[] { "/actuator/prometheus", "/actuator", "/actuator/health" }) {
			HttpResponse<String> response = get(this.port, path);

			assertThat(response.statusCode()).as(path).isNotEqualTo(200);
			assertThat(response.body()).as(path).doesNotContain("jvm_memory_used_bytes");
		}
	}

	private HttpResponse<String> get(int port, String path) throws Exception {
		return this.http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build(),
				HttpResponse.BodyHandlers.ofString());
	}

}
