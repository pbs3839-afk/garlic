package garlic.agentlogin.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import garlic.TestDb;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = "garlic.agent-login.register-per-hour=2")
class AgentLoginLimitTest {

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Value("${local.server.port}")
	private int port;

	@Test
	void 한_곳에서_한_시간에_정한_수보다_많이_등록하면_429다() throws Exception {
		HttpClient http = HttpClient.newHttpClient();
		String body = "{\"client_name\":\"test\",\"redirect_uris\":[\"http://127.0.0.1/callback\"]}";
		int[] statuses = new int[3];
		for (int i = 0; i < 3; i++) {
			HttpResponse<String> made = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + "/oauth/register"))
				.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(body))
				.build(), HttpResponse.BodyHandlers.ofString());
			statuses[i] = made.statusCode();
		}
		assertThat(statuses).containsExactly(201, 201, 429);
	}

}
