package garlic;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * 0단계 확인. 서버를 실제 포트에 띄우고 MCP 클라이언트가 보내는 것과 같은 HTTP 요청을 보낸다.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = "garlic.tokens=kim:test-token-kim:game|demo,lee:test-token-lee:demo")
class McpConnectionTest {

	private static final String KIM = "test-token-kim";

	private static final String LEE = "test-token-lee";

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

	private McpTestClient mcp;

	@BeforeEach
	void client() {
		TestItems.twoProjects(this.jdbc, this.dataSource);
		this.mcp = new McpTestClient(this.port);
	}

	@Test
	void 토큰이_없으면_401이고_이유를_알려_준다() throws Exception {
		HttpResponse<String> response = this.mcp.post("game", null, null, McpTestClient.INITIALIZE);

		assertThat(response.statusCode()).isEqualTo(401);
		assertThat(response.headers().firstValue("WWW-Authenticate")).isPresent();
		assertThat(this.mcp.errorBody(response).get("error").asString()).isEqualTo("token_missing");
	}

	@Test
	void 토큰이_틀리면_401이고_토큰이_없을_때와_다른_이유를_준다() throws Exception {
		HttpResponse<String> response = this.mcp.post("game", "wrong-token", null, McpTestClient.INITIALIZE);

		assertThat(response.statusCode()).isEqualTo(401);
		assertThat(this.mcp.errorBody(response).get("error").asString()).isEqualTo("token_invalid");
	}

	@Test
	void 토큰은_맞아도_들어갈_수_없는_프로젝트면_403이다() throws Exception {
		HttpResponse<String> response = this.mcp.post("game", LEE, null, McpTestClient.INITIALIZE);

		assertThat(response.statusCode()).isEqualTo(403);
		assertThat(this.mcp.errorBody(response).get("error").asString()).isEqualTo("project_not_allowed");
	}

	@Test
	void 프로젝트_키_형식이_틀리면_404다() throws Exception {
		HttpResponse<String> response = this.mcp.post("GAME", KIM, null, McpTestClient.INITIALIZE);

		assertThat(response.statusCode()).isEqualTo(404);
		assertThat(this.mcp.errorBody(response).get("error").asString()).isEqualTo("bad_project_key");
	}

	@Test
	void 프로젝트_키_없는_주소로는_MCP에_닿지_않는다() throws Exception {
		assertThat(this.mcp.postTo("/mcp", KIM, McpTestClient.INITIALIZE).statusCode()).isEqualTo(404);
	}

	@Test
	void 도구_목록에_brief가_읽기_전용으로_나온다() throws Exception {
		String session = this.mcp.openSession("game", KIM);

		JsonNode brief = tool(this.mcp.listTools("game", KIM, session), "brief");

		assertThat(brief.get("annotations").get("readOnlyHint").asBoolean()).isTrue();
		// 서버가 채우는 값(호출한 사람, 프로젝트)은 에이전트가 넣는 입력에 나오지 않는다.
		assertThat(brief.get("inputSchema").get("properties").propertyNames()).containsExactlyInAnyOrder("role",
				"days", "since");
		assertThat(brief.get("inputSchema").get("required")).as("role도 비워서 부를 수 있다").isEmpty();
	}

	@Test
	void brief는_토큰의_주인과_주소의_프로젝트를_안다() throws Exception {
		String session = this.mcp.openSession("game", KIM);

		assertThat(brief("game", KIM, session, "backend")).contains("호출한 사람: kim")
			.contains("프로젝트: game")
			.contains("역할: backend")
			.contains("기간: 7일");
	}

	@Test
	void 같은_토큰이라도_주소가_다르면_다른_프로젝트로_들어간다() throws Exception {
		String session = this.mcp.openSession("demo", KIM);

		assertThat(brief("demo", KIM, session, "qa")).contains("프로젝트: demo");
	}

	@Test
	void 남의_세션_번호를_써도_호출한_사람은_토큰으로_정해진다() throws Exception {
		String kimSession = this.mcp.openSession("demo", KIM);

		assertThat(brief("demo", LEE, kimSession, "qa")).contains("호출한 사람: lee");
	}

	@Test
	void brief는_없는_역할을_다른_도구와_같은_문장으로_거절한다() throws Exception {
		String session = this.mcp.openSession("game", KIM);

		McpTestClient.ToolResult result = this.mcp.callTool("game", KIM, session, "brief", Map.of("role", "ghost"));

		assertThat(result.isError()).isTrue();
		assertThat(result.text()).startsWith("거절: 이 프로젝트에 없는 역할이에요(ghost).").contains("role에 다음 중에서 적어 주세요");
	}

	private String brief(String project, String token, String session, String role) throws Exception {
		McpTestClient.ToolResult result = this.mcp.callTool(project, token, session, "brief", Map.of("role", role));
		assertThat(result.isError()).isFalse();
		return result.text();
	}

	private static JsonNode tool(JsonNode tools, String name) {
		for (JsonNode tool : tools) {
			if (name.equals(tool.get("name").asString())) {
				return tool;
			}
		}
		throw new AssertionError("도구 목록에 " + name + " 이 없다");
	}

}
