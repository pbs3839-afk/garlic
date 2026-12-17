package garlic.settingwatch.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import garlic.common.github.GithubFailure;
import garlic.common.github.GithubRateLimit;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class GithubReleaseClientTest {

	private static final String TOKEN = "ghp_test_secret_value";

	private HttpServer server;

	@AfterEach
	void 서버를_끈다() {
		if (this.server != null) {
			this.server.stop(0);
		}
	}

	@Test
	void 토큰_없이_최신_릴리스를_읽고_인가_헤더를_보내지_않는다() throws Exception {
		AtomicInteger stolen = new AtomicInteger();
		this.server = start((exchange) -> {
			if ("/stolen".equals(exchange.getRequestURI().getPath())) {
				stolen.incrementAndGet();
			}
			assertThat(exchange.getRequestURI().getPath()).isEqualTo("/repos/acme/skill/releases/latest");
			assertThat(exchange.getRequestHeaders().getFirst("Authorization")).isNull();
			assertThat(exchange.getRequestHeaders().getFirst("User-Agent")).isEqualTo("garlic-setting-watch");
			assertThat(exchange.getRequestHeaders().getFirst("Accept")).isEqualTo("application/vnd.github+json");
			byte[] body = "{\"tag_name\":\"v1.2.3\",\"html_url\":\"https://github.com/acme/skill/releases/tag/v1.2.3\"}"
				.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, body.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(body);
			}
		});

		RemoteRelease release = client("").latest("acme", "skill");

		assertThat(release.tag()).isEqualTo("v1.2.3");
		assertThat(release.notesUrl()).isEqualTo("https://github.com/acme/skill/releases/tag/v1.2.3");
		assertThat(stolen.get()).isZero();
	}

	@Test
	void 토큰은_인가_헤더로만_보내고_리다이렉트는_따라가지_않는다() throws Exception {
		AtomicInteger hits = new AtomicInteger();
		this.server = start((exchange) -> {
			hits.incrementAndGet();
			assertThat(exchange.getRequestURI().getPath()).isEqualTo("/repos/acme/skill/releases/latest");
			assertThat(exchange.getRequestHeaders().getFirst("Authorization")).isEqualTo("Bearer " + TOKEN);
			exchange.getResponseHeaders().add("Location", "/stolen");
			exchange.sendResponseHeaders(302, -1);
			exchange.close();
		});

		assertThatThrownBy(() -> client(TOKEN).latest("acme", "skill")).isInstanceOf(GithubFailure.class)
			.hasMessageNotContaining(TOKEN);
		assertThat(hits.get()).isEqualTo(1);
	}

	@Test
	void retry_after가_있는_403은_호출_한도이고_없는_403은_그_저장소의_실패이고_5xx는_잠깐의_실패다() throws Exception {
		this.server = start((exchange) -> {
			String path = exchange.getRequestURI().getPath();
			if (path.startsWith("/repos/acme/limited/")) {
				exchange.getResponseHeaders().add("retry-after", "60");
			}
			exchange.sendResponseHeaders(path.startsWith("/repos/acme/down/") ? 502 : 403, -1);
			exchange.close();
		});

		assertThatThrownBy(() -> client("").latest("acme", "limited")).isInstanceOf(GithubRateLimit.class);
		assertThatThrownBy(() -> client("").latest("acme", "blocked")).isInstanceOfSatisfying(GithubFailure.class,
				failure -> assertThat(failure.temporary()).isFalse());
		assertThatThrownBy(() -> client("").latest("acme", "down")).isInstanceOfSatisfying(GithubFailure.class,
				failure -> assertThat(failure.temporary()).isTrue());
	}

	@Test
	void 남은_횟수가_없으면_호출_한도로_본다() throws Exception {
		this.server = start((exchange) -> {
			exchange.getResponseHeaders().add("x-ratelimit-remaining", "0");
			exchange.sendResponseHeaders(403, -1);
			exchange.close();
		});

		assertThatThrownBy(() -> client(TOKEN).latest("acme", "skill")).isInstanceOf(GithubRateLimit.class)
			.hasMessageNotContaining(TOKEN);
	}

	@Test
	void 호출_한도면_그_예외를_던진다() throws Exception {
		this.server = start((exchange) -> {
			exchange.getResponseHeaders().add("x-ratelimit-remaining", "0");
			exchange.sendResponseHeaders(429, -1);
			exchange.close();
		});

		assertThatThrownBy(() -> client(TOKEN).latest("acme", "skill")).isInstanceOf(GithubRateLimit.class)
			.hasMessageNotContaining(TOKEN);
	}

	@Test
	void 릴리스가_없으면_태그_가운데_가장_큰_버전을_고른다() throws Exception {
		this.server = start((exchange) -> {
			String path = exchange.getRequestURI().getPath();
			if (path.endsWith("/releases/latest")) {
				exchange.sendResponseHeaders(404, -1);
				exchange.close();
				return;
			}
			assertThat(exchange.getRequestURI().getRawQuery()).isEqualTo("per_page=100");
			byte[] body = "[{\"name\":\"v0.1.0\"},{\"name\":\"v0.9.0\"},{\"name\":\"not-a-version\"}]"
				.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, body.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(body);
			}
		});

		RemoteRelease release = client("").latest("acme", "skill");

		assertThat(release.tag()).isEqualTo("v0.9.0");
		assertThat(release.notesUrl()).isEqualTo("https://github.com/acme/skill/releases/tag/v0.9.0");
	}

	@Test
	void 태그에서는_프리릴리스보다_정식_버전을_고르고_정식이_없을_때만_프리릴리스를_고른다() throws Exception {
		String[] tags = { "[{\"name\":\"v1.0.0-rc.1\"},{\"name\":\"v0.9.0\"},{\"name\":\"v1.1.0-beta\"},{\"name\":\"v0.8.0\"}]",
				"[{\"name\":\"v1.0.0-rc.1\"},{\"name\":\"v1.0.0-rc.2\"},{\"name\":\"v0.9.0-beta\"}]" };
		String[] picked = new String[1];
		this.server = start((exchange) -> {
			if (exchange.getRequestURI().getPath().endsWith("/releases/latest")) {
				exchange.sendResponseHeaders(404, -1);
				exchange.close();
				return;
			}
			byte[] body = picked[0].getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, body.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(body);
			}
		});

		picked[0] = tags[0];
		assertThat(client("").latest("acme", "skill").tag()).isEqualTo("v0.9.0");
		picked[0] = tags[1];
		assertThat(client("").latest("acme", "skill").tag()).isEqualTo("v1.0.0-rc.2");
	}

	private GithubReleaseClient client(String token) {
		return new GithubReleaseClient(URI.create("http://127.0.0.1:" + this.server.getAddress().getPort()), token);
	}

	private HttpServer start(com.sun.net.httpserver.HttpHandler handler) throws IOException {
		HttpServer created = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		created.createContext("/", handler);
		created.start();
		return created;
	}

}
