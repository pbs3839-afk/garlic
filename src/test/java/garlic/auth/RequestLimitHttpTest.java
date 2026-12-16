package garlic.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;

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

/** 토큰 하나가 1분 한도를 넘기면 429와 Retry-After를 받고, 다른 토큰은 그대로 받는다. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = { "garlic.tokens=kim:test-token-kim:game,lee:test-token-lee:game",
				"garlic.limits.requests-per-minute=3" })
class RequestLimitHttpTest {

	private static final String CHECK = "/p/game/claims/check";

	private static final String BODY = "{\"path\":\"a/b.ts\",\"branch\":\"feat/x\"}";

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
	void 한도를_넘긴_토큰만_429다() throws Exception {
		McpTestClient client = new McpTestClient(this.port);
		for (int i = 0; i < 3; i++) {
			assertThat(client.postTo(CHECK, "test-token-kim", BODY).statusCode()).isEqualTo(200);
		}

		HttpResponse<String> over = client.postTo(CHECK, "test-token-kim", BODY);

		assertThat(over.statusCode()).isEqualTo(429);
		assertThat(over.body()).contains("too_many_requests").contains("3번");
		assertThat(Long.parseLong(over.headers().firstValue("Retry-After").orElseThrow())).isBetween(1L, 20L);
		assertThat(client.postTo(CHECK, "test-token-lee", BODY).statusCode()).isEqualTo(200);
	}

}
