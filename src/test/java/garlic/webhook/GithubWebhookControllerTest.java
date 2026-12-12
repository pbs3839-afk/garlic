package garlic.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import javax.sql.DataSource;

import garlic.TestDb;
import garlic.TestItems;
import garlic.project.repository.ProjectRepository;
import garlic.webhook.service.GithubSignature;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class GithubWebhookControllerTest {

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	private static final String SECRET = "w".repeat(40);

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private DataSource dataSource;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private ProjectRepository projects;

	@Test
	void 비밀값이_없으면_404_서명이_틀리면_401_맞으면_204다() throws Exception {
		TestItems.twoProjects(this.jdbc, this.dataSource);
		byte[] body = "{\"zen\":\"Keep it logically awesome.\"}".getBytes(StandardCharsets.UTF_8);
		this.projects.setWebhookSecret("demo", null, "test", System.currentTimeMillis());
		assertThat(post("demo", GithubSignature.sign(SECRET, body), body)).isEqualTo(404);
		assertThat(post("nothing", GithubSignature.sign(SECRET, body), body)).isEqualTo(404);

		this.projects.setWebhookSecret("game", SECRET, "test", System.currentTimeMillis());
		assertThat(post("game", null, body)).isEqualTo(401);
		assertThat(post("game", GithubSignature.sign("x".repeat(40), body), body)).isEqualTo(401);
		assertThat(post("game", "sha1=abc", body)).isEqualTo(401);
		assertThat(post("game", GithubSignature.sign(SECRET, body), body)).isEqualTo(204);
	}

	private int post(String project, String signature, byte[] body) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + "/hooks/github/" + project))
			.header("Content-Type", "application/json")
			.header("X-GitHub-Event", "ping")
			.POST(HttpRequest.BodyPublishers.ofByteArray(body));
		if (signature != null) {
			request.header("X-Hub-Signature-256", signature);
		}
		return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
	}

}
