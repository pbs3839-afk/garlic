package garlic;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 시험에서 쓰는 MCP 클라이언트. Claude Code가 보내는 것과 같은 HTTP 요청을 보낸다.
 */
public final class McpTestClient {

	public static final String INITIALIZE = """
			{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18",\
			"capabilities":{},"clientInfo":{"name":"test","version":"0"}}}""";

	/** 도구가 돌려준 것. 거절이면 isError가 true다. */
	public record ToolResult(boolean isError, String text) {
	}

	private final HttpClient http = HttpClient.newHttpClient();

	private final JsonMapper json = JsonMapper.builder().build();

	private final int port;

	public McpTestClient(int port) {
		this.port = port;
	}

	/** 접속해서 세션 번호를 받는다. */
	public String openSession(String project, String token) throws IOException, InterruptedException {
		return openSession(project, token, INITIALIZE);
	}

	/** 프로그램 이름(initialize의 clientInfo.name)을 정해 접속한다. null이면 clientInfo를 빼고 보낸다. */
	public String openSessionAs(String project, String token, String clientName)
			throws IOException, InterruptedException {
		Map<String, Object> params = new java.util.LinkedHashMap<>();
		params.put("protocolVersion", "2025-06-18");
		params.put("capabilities", Map.of());
		if (clientName != null) {
			params.put("clientInfo", Map.of("name", clientName, "version", "0"));
		}
		return openSession(project, token,
				this.json.writeValueAsString(Map.of("jsonrpc", "2.0", "id", 1, "method", "initialize", "params", params)));
	}

	private String openSession(String project, String token, String initialize)
			throws IOException, InterruptedException {
		HttpResponse<String> response = post(project, token, null, initialize);
		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(result(response).get("serverInfo").get("name").asString()).isEqualTo("garlic");
		String session = response.headers().firstValue("Mcp-Session-Id").orElseThrow();

		HttpResponse<String> initialized = post(project, token, session, """
				{"jsonrpc":"2.0","method":"notifications/initialized"}""");
		assertThat(initialized.statusCode()).isEqualTo(202);
		return session;
	}

	public JsonNode listTools(String project, String token, String session) throws IOException, InterruptedException {
		return result(post(project, token, session, """
				{"jsonrpc":"2.0","id":2,"method":"tools/list"}""")).get("tools");
	}

	public ToolResult callTool(String project, String token, String session, String tool,
			Map<String, Object> arguments) throws IOException, InterruptedException {
		String body = this.json.writeValueAsString(Map.of("jsonrpc", "2.0", "id", 3, "method", "tools/call", "params",
				Map.of("name", tool, "arguments", arguments)));
		JsonNode result = result(post(project, token, session, body));
		return new ToolResult(result.get("isError").asBoolean(), result.get("content").get(0).get("text").asString());
	}

	public HttpResponse<String> post(String project, String token, String session, String body)
			throws IOException, InterruptedException {
		return send("/p/" + project + "/mcp", token, session, body);
	}

	/** 주소를 직접 적어 보낸다. 프로젝트 키가 없는 주소를 시험할 때 쓴다. */
	public HttpResponse<String> postTo(String path, String token, String body)
			throws IOException, InterruptedException {
		return send(path, token, null, body);
	}

	/** 응답은 JSON 한 덩어리이거나 SSE다. SSE면 data: 줄에서 꺼낸다. */
	public JsonNode result(HttpResponse<String> response) {
		assertThat(response.statusCode()).isEqualTo(200);
		JsonNode message = this.json.readTree(body(response));
		assertThat(message.has("error")).as("JSON-RPC 오류: %s", message.get("error")).isFalse();
		return message.get("result");
	}

	public JsonNode errorBody(HttpResponse<String> response) {
		return this.json.readTree(response.body());
	}

	private HttpResponse<String> send(String path, String token, String session, String body)
			throws IOException, InterruptedException {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + path))
			.header("Content-Type", "application/json")
			.header("Accept", "application/json, text/event-stream")
			.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		if (session != null) {
			request.header("Mcp-Session-Id", session).header("MCP-Protocol-Version", "2025-06-18");
		}
		return this.http.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
	}

	private static String body(HttpResponse<String> response) {
		String contentType = response.headers().firstValue("Content-Type").orElse("");
		if (contentType.startsWith("text/event-stream")) {
			return response.body()
				.lines()
				.filter(line -> line.startsWith("data:"))
				.map(line -> line.substring("data:".length()))
				.findFirst()
				.orElseThrow();
		}
		return response.body();
	}

}
