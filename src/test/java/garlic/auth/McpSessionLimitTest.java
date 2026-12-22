package garlic.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;

import javax.sql.DataSource;

import garlic.McpTestClient;
import garlic.TestDb;
import garlic.TestItems;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** MCP 세션은 한도까지만 열리고, 쓰는 세션은 남고, 쓰지 않는 세션은 정리되어 자리가 난다. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = { "garlic.tokens=kim:test-token-kim:game",
				"spring.ai.mcp.server.streamable-http.max-sessions=1",
				"spring.ai.mcp.server.streamable-http.session-idle-timeout=2s" })
class McpSessionLimitTest {

	private static final String KIM = "test-token-kim";

	private static final String LIST_TOOLS = "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}";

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

	@BeforeEach
	void 프로젝트를_만든다() {
		TestItems.twoProjects(this.jdbc, this.dataSource);
	}

	@Test
	void 한도를_넘긴_세션은_503이고_쓰는_세션은_남고_쉬는_세션은_정리된다() throws Exception {
		McpTestClient client = new McpTestClient(this.port);
		String first = client.openSession("game", KIM);

		assertThat(initialize(client).statusCode()).isEqualTo(503);

		// 유휴 시간(2초)의 두 배를 넘겨도 계속 쓰는 세션은 남는다.
		Instant busyUntil = Instant.now().plus(Duration.ofSeconds(5));
		while (Instant.now().isBefore(busyUntil)) {
			assertThat(client.post("game", KIM, first, LIST_TOOLS).statusCode()).isEqualTo(200);
			Thread.sleep(300);
		}

		Instant giveUp = Instant.now().plus(Duration.ofSeconds(15));
		int status = 503;
		while (status == 503 && Instant.now().isBefore(giveUp)) {
			Thread.sleep(200);
			status = initialize(client).statusCode();
		}
		assertThat(status).isEqualTo(200);
		// 404를 받은 MCP 클라이언트는 새 세션을 연다.
		assertThat(client.post("game", KIM, first, LIST_TOOLS).statusCode()).isEqualTo(404);
	}

	private static HttpResponse<String> initialize(McpTestClient client) throws Exception {
		return client.post("game", KIM, null, McpTestClient.INITIALIZE);
	}

}
