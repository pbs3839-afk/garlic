package garlic.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import garlic.TestDb;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = { "garlic.security.hsts=true", "garlic.security.hsts-max-age=600",
				"garlic.auth.limit.max-failures=2" })
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class DeploySettingsTest {

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Value("${local.server.port}")
	private int port;

	private final HttpClient http = HttpClient.newHttpClient();

	@Test
	@Order(1)
	void HTTPS만_쓰게_하는_헤더를_켜면_거절하는_답까지_모든_응답에_붙는다() throws Exception {
		for (String path : new String[] { "/p/game/claims/check", "/p/game/mcp", "/api/me", "/", "/p/GAME/x" }) {
			HttpResponse<String> response = get(path, null, "198.51.100.1");

			assertThat(response.headers().firstValue("Strict-Transport-Security")).as(path).hasValue("max-age=600");
		}
	}

	@Test
	@Order(2)
	void 프록시_설정을_켜지_않으면_헤더에_적힌_주소를_믿지_않고_직접_연결한_주소로_센다() throws Exception {
		assertThat(get("/p/game/mcp", "wrong-token", "198.51.100.1").statusCode()).isEqualTo(401);
		assertThat(get("/p/game/mcp", "wrong-token", "198.51.100.2").statusCode()).isEqualTo(401);

		HttpResponse<String> blocked = get("/p/game/mcp", "wrong-token", "198.51.100.3");

		assertThat(blocked.statusCode()).isEqualTo(429);
		assertThat(blocked.headers().firstValue("Retry-After")).isPresent();
		assertThat(blocked.headers().firstValue("Strict-Transport-Security")).hasValue("max-age=600");
	}

	private HttpResponse<String> get(String path, String token, String from) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + path))
			.header("X-Forwarded-For", from)
			.GET();
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return this.http.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
	}

}
