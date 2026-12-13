package garlic.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import javax.sql.DataSource;

import garlic.McpTestClient;
import garlic.TestDb;
import garlic.TestItems;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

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

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = { "garlic.tokens=kim:test-token-kim:game,lee:test-token-lee:demo",
				"garlic.auth.limit.max-failures=3",
				"server.tomcat.remoteip.remote-ip-header=X-Forwarded-For" })
class TokenLimitTest {

	private static final String KIM = "test-token-kim";

	private static final String LEE = "test-token-lee";

	private static final String OLD_APPROVER = "test-admin-han";

	private static final String MCP = "/p/game/mcp";

	private static final String CHECK = "/p/game/claims/check";

	private static final String OLD_ADMIN = "/p/game/admin/api/session";

	static final class Hand extends Clock {

		private volatile long ahead;

		void pass(Duration time) {
			this.ahead += time.toMillis();
		}

		@Override
		public long millis() {
			return System.currentTimeMillis() + this.ahead;
		}

		@Override
		public Instant instant() {
			return Instant.ofEpochMilli(millis());
		}

		@Override
		public ZoneId getZone() {
			return ZoneId.of("UTC");
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}

	}

	@TestConfiguration
	static class Clocks {

		@Bean
		@Primary
		Hand hand() {
			return new Hand();
		}

	}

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

	@Autowired
	private Hand clock;

	private final HttpClient http = HttpClient.newHttpClient();

	private final JsonMapper json = JsonMapper.builder().build();

	@BeforeEach
	void 프로젝트를_만든다() {
		TestItems.twoProjects(this.jdbc, this.dataSource);
	}

	@Test
	void 같은_곳에서_정한_횟수만큼_틀리면_다음_요청부터_429이고_언제_다시_보낼지_알려_준다() throws Exception {
		String from = "198.51.100.1";
		for (int i = 0; i < 3; i++) {
			HttpResponse<String> wrong = send(MCP, "wrong-token-" + i, from);
			assertThat(wrong.statusCode()).isEqualTo(401);
			assertThat(error(wrong)).isEqualTo("token_invalid");
		}

		HttpResponse<String> blocked = send(MCP, "wrong-token-3", from);

		assertThat(blocked.statusCode()).isEqualTo(429);
		assertThat(error(blocked)).isEqualTo("too_many_attempts");
		assertThat(this.json.readTree(blocked.body()).get("message").asString()).contains("15분 뒤에 다시 보내 주세요");
		long retryAfter = Long.parseLong(blocked.headers().firstValue("Retry-After").orElseThrow());
		assertThat(retryAfter).isBetween(890L, 900L);
		assertThat(blocked.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");
	}

	@Test
	void 막힌_동안에는_맞는_토큰도_받지_않고_다른_곳은_그대로_받는다() throws Exception {
		String from = "198.51.100.2";
		block(from);

		assertThat(send(MCP, KIM, from).statusCode()).isEqualTo(429);
		assertThat(send(CHECK, KIM, from).statusCode()).isEqualTo(429);
		assertThat(send(MCP, null, from).statusCode()).isEqualTo(429);
		assertThat(send(MCP, KIM, "198.51.100.3").statusCode()).isEqualTo(200);
	}

	@Test
	void 막는_시간이_지나면_다시_받는다() throws Exception {
		String from = "198.51.100.4";
		block(from);
		assertThat(send(MCP, KIM, from).statusCode()).isEqualTo(429);

		this.clock.pass(Duration.ofMinutes(15));

		assertThat(send(MCP, KIM, from).statusCode()).isEqualTo(200);
	}

	@Test
	void 토큰이_없는_요청과_다른_프로젝트의_토큰은_세지_않는다() throws Exception {
		String from = "198.51.100.5";
		for (int i = 0; i < 5; i++) {
			assertThat(error(send(MCP, null, from))).isEqualTo("token_missing");
			assertThat(error(send(MCP, LEE, from))).isEqualTo("project_not_allowed");
		}

		assertThat(send(MCP, KIM, from).statusCode()).isEqualTo(200);
	}

	@Test
	void 맞는_토큰이_사이에_와도_틀린_횟수는_지워지지_않는다() throws Exception {
		String from = "198.51.100.6";
		send(MCP, "wrong-token", from);
		send(MCP, "wrong-token", from);
		assertThat(send(MCP, KIM, from).statusCode()).isEqualTo(200);
		send(MCP, "wrong-token", from);

		assertThat(send(MCP, KIM, from).statusCode()).isEqualTo(429);
	}

	@Test
	void 훅_주소와_옛_사람용_주소로_틀린_것도_같은_곳의_횟수로_센다() throws Exception {
		String from = "198.51.100.7";
		assertThat(error(send(CHECK, "wrong-token", from))).isEqualTo("token_invalid");
		assertThat(error(send(OLD_ADMIN, "wrong-token", from))).isEqualTo("token_invalid");
		assertThat(error(send(MCP, "wrong-token", from))).isEqualTo("token_invalid");

		assertThat(error(send(CHECK, KIM, from))).isEqualTo("too_many_attempts");
	}

	@Test
	void 폐기된_토큰과_옛_사람용_토큰처럼_서버가_아는_값은_세지_않는다() throws Exception {
		String from = "198.51.100.9";
		String revoked = "garlic_m_revoked-token-for-limit-test";
		long now = System.currentTimeMillis();
		this.jdbc.update("INSERT INTO members(project,name,kind,token_hash,created_by,created_at) "
				+ "VALUES ('game','han','approver',?,'test',?)", Tokens.hash(OLD_APPROVER), now);
		this.jdbc.update("INSERT INTO members(project,name,kind,token_hash,created_by,created_at) "
				+ "VALUES ('game','gone','member',?,'test',?)", Tokens.hash(revoked), now);
		this.jdbc.update("UPDATE members SET status='revoked', revoked_by='test', revoked_at=? WHERE token_hash=?", now,
				Tokens.hash(revoked));
		for (int i = 0; i < 5; i++) {
			assertThat(error(send(MCP, revoked, from))).isEqualTo("token_invalid");
			assertThat(error(send(MCP, OLD_APPROVER, from))).isEqualTo("token_invalid");
		}

		assertThat(send(MCP, KIM, from).statusCode()).isEqualTo(200);
	}

	@Test
	void 보낸_사람이_헤더_앞에_주소를_지어내_붙여도_프록시가_적은_주소로_센다() throws Exception {
		String from = "198.51.100.8";
		for (int i = 0; i < 3; i++) {
			assertThat(send(MCP, "wrong-token", "192.0.2." + (i + 1) + ", " + from).statusCode()).isEqualTo(401);
		}

		assertThat(send(MCP, KIM, "192.0.2.9, " + from).statusCode()).isEqualTo(429);
		assertThat(send(MCP, KIM, "192.0.2.1").statusCode()).isEqualTo(200);
	}

	private void block(String from) throws Exception {
		for (int i = 0; i < 3; i++) {
			assertThat(send(MCP, "wrong-token", from).statusCode()).isEqualTo(401);
		}
	}

	private String error(HttpResponse<String> response) {
		return this.json.readTree(response.body()).get("error").asString();
	}

	private HttpResponse<String> send(String path, String token, String from) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + path))
			.header("X-Forwarded-For", from);
		if (path.endsWith("/mcp")) {
			request.header("Content-Type", "application/json")
				.header("Accept", "application/json, text/event-stream")
				.POST(HttpRequest.BodyPublishers.ofString(McpTestClient.INITIALIZE, StandardCharsets.UTF_8));
		}
		else {
			request.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString("{}", StandardCharsets.UTF_8));
		}
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return this.http.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
	}

}
