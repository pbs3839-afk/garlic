package garlic.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import garlic.TestTeam;
import garlic.TestDb;
import garlic.login.controller.Browser;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = { "garlic.login.fake=true", "garlic.auth.limit.max-failures=0", "garlic.limits.signups-per-day=3",
				"garlic.limits.projects-per-day=2", "garlic.limits.items-per-day=1", "garlic.limits.tasks-per-day=1" })
class DailyLimitsApiTest {

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Value("${local.server.port}")
	private int port;

	@Test
	void 가입과_프로젝트_만들기와_화면의_쓰기는_하루_한도에서_429로_멈춘다() throws Exception {
		Browser boss = TestTeam.signedIn(this.port, TestTeam.OWNER_EMAIL);
		assertThat(boss.post("/api/projects", Map.of("key", "limit1", "label", "하나")).statusCode()).isEqualTo(200);
		assertThat(boss.post("/api/projects", Map.of("key", "limit2", "label", "둘")).statusCode()).isEqualTo(200);
		assertThat(limited(boss.post("/api/projects", Map.of("key", "limit3", "label", "셋"))))
			.isEqualTo("내 계정에서 최근 24시간의 새 프로젝트 수가 하루 한도(2개)에 닿았어요. 내일 다시 해 주시고, 급하면 서버를 맡은 사람에게 말해 주세요.");

		assertThat(boss.post("/api/projects/limit1/items", item("첫째")).statusCode()).isEqualTo(200);
		assertThat(limited(boss.post("/api/projects/limit1/items", item("둘째")))).startsWith("이 프로젝트에서 최근 24시간의 항목 수가");
		assertThat(boss.post("/api/projects/limit2/items", item("다른 프로젝트")).statusCode()).isEqualTo(200);

		assertThat(boss.post("/api/projects/limit1/tasks", Map.of("title", "첫째")).statusCode()).isEqualTo(200);
		assertThat(limited(boss.post("/api/projects/limit1/tasks", Map.of("title", "둘째")))).startsWith("이 프로젝트에서 최근 24시간의 할 일 수가");

		TestTeam.signedIn(this.port, "kim@garlic.test");
		TestTeam.signedIn(this.port, "lee@garlic.test");
		Browser late = new Browser(this.port);
		HttpResponse<String> refused = late.login("han@garlic.test");
		assertThat(Browser.location(refused)).isEqualTo("/login?refused=1");
		JsonNode refusal = late.json(late.get("/auth/refusal"));
		assertThat(refusal.get("error").asString()).isEqualTo("daily_limit");
		assertThat(refusal.get("message").asString()).startsWith("이 서버에서 최근 24시간의 새 가입 수가 하루 한도(3개)에 닿았어요.");
		assertThat(TestTeam.signedIn(this.port, TestTeam.OWNER_EMAIL)).as("이미 가입한 사람은 그대로 로그인한다").isNotNull();
	}

	private static Map<String, Object> item(String title) {
		Map<String, Object> body = new HashMap<>();
		body.put("kind", "term");
		body.put("title", title);
		body.put("summary", "한도 시험");
		body.put("roles", List.of("common"));
		return body;
	}

	private String limited(HttpResponse<String> response) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(429);
		JsonNode body = new Browser(this.port).json(response);
		assertThat(body.get("error").asString()).isEqualTo("daily_limit");
		return body.get("message").asString();
	}

}
