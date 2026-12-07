package garlic.agentlogin.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import garlic.McpTestClient;
import garlic.auth.Tokens;
import garlic.login.controller.Browser;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class AgentSteps {

	static final String REDIRECT = "http://localhost:53682/callback";

	private final int port;

	private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

	private final JsonMapper json = JsonMapper.builder().build();

	AgentSteps(int port) {
		this.port = port;
	}

	private final Map<String, String> projects = new java.util.HashMap<>();

	String resource(String project) {
		return base() + "/p/" + project + "/mcp";
	}

	String base() {
		return "http://localhost:" + this.port;
	}

	JsonNode read(HttpResponse<String> response) {
		return this.json.readTree(response.body());
	}

	Browser boss(String project) throws Exception {
		Browser b = new Browser(this.port);
		assertThat(b.login("boss@garlic.test").statusCode()).isEqualTo(302);
		HttpResponse<String> made = b.post("/api/projects", Map.of("key", project, "label", project + " 프로젝트"));
		assertThat(made.statusCode()).as(made.body()).isIn(200, 409);
		return b;
	}

	Browser member(Browser owner, String project, String email) throws Exception {
		HttpResponse<String> sent = owner.post("/api/projects/" + project + "/invites",
				Map.of("email", email, "role", "member"));
		assertThat(sent.statusCode()).as(sent.body()).isEqualTo(200);
		String link = owner.json(sent).get("inviteUrl").asString();
		Browser b = new Browser(this.port);
		b.get(Browser.path(link));
		b.login(email, email.substring(0, email.indexOf('@')), true, "/invite");
		assertThat(b.post("/api/invite/accept", null).statusCode()).isEqualTo(200);
		return b;
	}

	record Agent(String clientId, String verifier, String challenge) {
	}

	Agent register() throws Exception {
		return register(REDIRECT);
	}

	Agent register(String redirect) throws Exception {
		HttpResponse<String> made = postJson("/oauth/register",
				Map.of("client_name", "Claude Code (garlic)", "redirect_uris", List.of(redirect), "grant_types",
						List.of("authorization_code", "refresh_token"), "token_endpoint_auth_method", "none"));
		assertThat(made.statusCode()).as(made.body()).isEqualTo(201);
		String verifier = Tokens.random() + Tokens.random();
		String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(Tokens.sha256(verifier));
		return new Agent(this.json.readTree(made.body()).get("client_id").asString(), verifier, challenge);
	}

	String authorizeUrl(Agent agent, String project, String scope) {
		return authorizeUrl(agent, project, scope, REDIRECT);
	}

	String authorizeUrl(Agent agent, String project, String scope, String redirect) {
		Map<String, String> params = new LinkedHashMap<>();
		params.put("response_type", "code");
		params.put("client_id", agent.clientId());
		params.put("redirect_uri", redirect);
		params.put("code_challenge", agent.challenge());
		params.put("code_challenge_method", "S256");
		params.put("state", "test-state-1");
		params.put("scope", scope);
		params.put("resource", base() + "/p/" + project + "/mcp");
		return "/oauth/authorize?" + form(params);
	}

	String approve(Browser person, Agent agent, String project, String scope) throws Exception {
		HttpResponse<String> started = person.get(authorizeUrl(agent, project, scope));
		assertThat(started.statusCode()).as(started.body()).isEqualTo(302);
		String consent = Browser.location(started);
		assertThat(consent).startsWith("/connect-agent?request=");
		String id = Browser.query(base() + consent).get("request");
		HttpResponse<String> approved = person.post("/api/agent-login/requests/" + id + "/approve", null);
		assertThat(approved.statusCode()).as(approved.body()).isEqualTo(200);
		String redirectTo = person.json(approved).get("redirectTo").asString();
		this.projects.put(redirectTo, project);
		return redirectTo;
	}

	JsonNode exchange(Agent agent, String redirectTo) throws Exception {
		return exchange(agent, redirectTo, this.projects.get(redirectTo));
	}

	JsonNode exchange(Agent agent, String redirectTo, String project) throws Exception {
		HttpResponse<String> got = token(Map.of("grant_type", "authorization_code", "code",
				Browser.query(redirectTo).get("code"), "redirect_uri", REDIRECT, "client_id", agent.clientId(),
				"code_verifier", agent.verifier(), "resource", resource(project)));
		assertThat(got.statusCode()).as(got.body()).isEqualTo(200);
		return this.json.readTree(got.body());
	}

	HttpResponse<String> token(Map<String, String> fields) throws Exception {
		return send(HttpRequest.newBuilder(URI.create(base() + "/oauth/token"))
			.header("Content-Type", "application/x-www-form-urlencoded")
			.POST(HttpRequest.BodyPublishers.ofString(form(fields))));
	}

	HttpResponse<String> postJson(String path, Object body) throws Exception {
		return send(HttpRequest.newBuilder(URI.create(base() + path))
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(this.json.writeValueAsString(body))));
	}

	HttpResponse<String> get(String path) throws Exception {
		return send(HttpRequest.newBuilder(URI.create(base() + path)).GET());
	}

	HttpResponse<String> send(HttpRequest.Builder builder) throws Exception {
		return this.http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
	}

	static String form(Map<String, String> fields) {
		return fields.entrySet()
			.stream()
			.map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "="
					+ URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
			.collect(Collectors.joining("&"));
	}

	int mcp(String project, String token) throws Exception {
		return new McpTestClient(this.port).post(project, token, null, McpTestClient.INITIALIZE).statusCode();
	}

	String error(HttpResponse<String> response, int status) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		JsonNode body = this.json.readTree(response.body());
		return body.get("error").asString();
	}

}
