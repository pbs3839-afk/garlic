package garlic.login.controller;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import garlic.login.service.FakeProvider;
import garlic.login.service.SessionService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public final class Browser {

	private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

	private final JsonMapper json = JsonMapper.builder().build();

	private final String base;

	public final Map<String, String> cookies = new LinkedHashMap<>();

	public List<String> lastSetCookies = List.of();

	public String csrf;

	public Browser(int port) {
		this.base = "http://localhost:" + port;
	}

	public String origin() {
		return this.base;
	}

	public HttpResponse<String> get(String path) throws Exception {
		return send(request(path).GET());
	}

	public HttpResponse<String> post(String path, Object body) throws Exception {
		return send(json(request(path), body, "POST", this.origin(), this.csrf));
	}

	public HttpResponse<String> patch(String path, Object body) throws Exception {
		return send(json(request(path), body, "PATCH", this.origin(), this.csrf));
	}

	public HttpResponse<String> postWith(String path, Object body, String origin, String csrf) throws Exception {
		return send(json(request(path), body, "POST", origin, csrf));
	}

	public HttpResponse<String> postText(String path, String body) throws Exception {
		return send(request(path).header("Content-Type", "application/json")
			.header("Origin", this.origin())
			.header(SessionService.CSRF_HEADER, this.csrf)
			.POST(HttpRequest.BodyPublishers.ofString(body)));
	}

	public HttpResponse<String> postAs(String path, String contentType, String body) throws Exception {
		return send(request(path).header("Content-Type", contentType)
			.header("Origin", this.origin())
			.header(SessionService.CSRF_HEADER, this.csrf)
			.POST(HttpRequest.BodyPublishers.ofString(body)));
	}

	public HttpResponse<String> form(String path, Map<String, String> fields) throws Exception {
		String body = fields.entrySet()
			.stream()
			.map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "="
					+ URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
			.collect(Collectors.joining("&"));
		return send(request(path).header("Content-Type", "application/x-www-form-urlencoded")
			.header("Origin", this.base)
			.POST(HttpRequest.BodyPublishers.ofString(body)));
	}

	public HttpResponse<String> login(String email, String name, boolean verified, String next) throws Exception {
		HttpResponse<String> start = get("/auth/google" + (next == null ? "" : "?next=" + URLEncoder.encode(next, StandardCharsets.UTF_8)));
		if (start.statusCode() != 302) {
			return start;
		}
		Map<String, String> query = query(location(start));
		Map<String, String> fields = new LinkedHashMap<>(query);
		fields.remove("client_id");
		fields.put("email", email);
		fields.put("name", name);
		if (verified) {
			fields.put("verified", "true");
		}
		HttpResponse<String> granted = form(FakeProvider.AUTHORIZE, fields);
		HttpResponse<String> back = get(path(location(granted)));
		if (back.statusCode() == 302 && this.cookies.containsKey(SessionService.COOKIE)) {
			JsonNode me = json(get("/api/me"));
			if (me != null && me.has("csrf")) {
				this.csrf = me.get("csrf").asString();
			}
		}
		return back;
	}

	public HttpResponse<String> login(String email) throws Exception {
		return login(email, email.substring(0, email.indexOf('@')), true, null);
	}

	public JsonNode json(HttpResponse<String> response) {
		try {
			return this.json.readTree(response.body());
		}
		catch (RuntimeException e) {
			return null;
		}
	}

	public static String location(HttpResponse<String> response) {
		return response.headers().firstValue("Location").orElseThrow();
	}

	public static String path(String url) {
		URI uri = URI.create(url);
		return uri.getRawPath() + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
	}

	public static Map<String, String> query(String url) {
		Map<String, String> result = new LinkedHashMap<>();
		String raw = URI.create(url).getRawQuery();
		if (raw != null) {
			for (String pair : raw.split("&")) {
				int eq = pair.indexOf('=');
				result.put(java.net.URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
						java.net.URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
			}
		}
		return result;
	}

	private HttpRequest.Builder request(String path) {
		HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(this.base + path));
		if (!this.cookies.isEmpty()) {
			builder.header("Cookie", this.cookies.entrySet()
				.stream()
				.map(e -> e.getKey() + "=" + e.getValue())
				.collect(Collectors.joining("; ")));
		}
		return builder;
	}

	private HttpRequest.Builder json(HttpRequest.Builder builder, Object body, String method, String origin,
			String csrf) {
		builder.header("Content-Type", "application/json");
		if (origin != null) {
			builder.header("Origin", origin);
		}
		if (csrf != null) {
			builder.header(SessionService.CSRF_HEADER, csrf);
		}
		String text = (body == null) ? "{}" : this.json.writeValueAsString(body);
		return builder.method(method, HttpRequest.BodyPublishers.ofString(text));
	}

	private HttpResponse<String> send(HttpRequest.Builder builder) throws Exception {
		HttpResponse<String> response = this.http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
		this.lastSetCookies = response.headers().allValues("Set-Cookie");
		for (String header : this.lastSetCookies) {
			String pair = header.split(";", 2)[0];
			int eq = pair.indexOf('=');
			String name = pair.substring(0, eq);
			String value = pair.substring(eq + 1);
			if (value.isEmpty() || header.contains("Max-Age=0")) {
				this.cookies.remove(name);
			}
			else {
				this.cookies.put(name, value);
			}
		}
		return response;
	}

}
