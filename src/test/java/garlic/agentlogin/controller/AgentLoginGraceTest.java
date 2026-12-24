package garlic.agentlogin.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.Map;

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
		properties = { "garlic.login.fake=true", "garlic.auth.limit.max-failures=0" })
class AgentLoginGraceTest {

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Value("${local.server.port}")
	private int port;

	@Test
	void 바꾼_지_얼마_안_된_옛_갱신_토큰은_거절만_하고_연결은_살린다() throws Exception {
		AgentSteps steps = new AgentSteps(this.port);
		Browser boss = steps.boss("grace1");
		AgentSteps.Agent agent = steps.register();
		JsonNode tokens = steps.exchange(agent, steps.approve(boss, agent, "grace1", "mcp"));
		String refresh = tokens.get("refresh_token").asString();
		HttpResponse<String> first = steps.token(Map.of("grant_type", "refresh_token", "refresh_token", refresh,
				"client_id", agent.clientId(), "resource", steps.resource("grace1")));
		assertThat(first.statusCode()).isEqualTo(200);
		String access2 = steps.read(first).get("access_token").asString();

		HttpResponse<String> second = steps.token(Map.of("grant_type", "refresh_token", "refresh_token", refresh,
				"client_id", agent.clientId(), "resource", steps.resource("grace1")));
		assertThat(steps.error(second, 400)).isEqualTo("invalid_grant");
		assertThat(steps.mcp("grace1", access2)).isEqualTo(200);

		// 한 번 더 바꾸면 처음 토큰은 바로 전 것이 아니라서, 바꾼 지 얼마 안 됐어도 끊는다.
		HttpResponse<String> third = steps.token(Map.of("grant_type", "refresh_token", "refresh_token",
				steps.read(first).get("refresh_token").asString(), "client_id", agent.clientId(), "resource", steps.resource("grace1")));
		String access3 = steps.read(third).get("access_token").asString();
		assertThat(steps.mcp("grace1", access3)).isEqualTo(200);
		assertThat(steps.error(steps.token(Map.of("grant_type", "refresh_token", "refresh_token", refresh, "client_id",
				agent.clientId(), "resource", steps.resource("grace1"))), 400)).isEqualTo("invalid_grant");
		assertThat(steps.mcp("grace1", access3)).isEqualTo(401);
	}

}
