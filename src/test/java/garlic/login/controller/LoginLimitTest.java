package garlic.login.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import garlic.TestDb;
import garlic.login.service.SessionService;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = { "garlic.login.fake=true", "garlic.auth.limit.max-failures=3",
				"server.tomcat.remoteip.remote-ip-header=X-Forwarded-For" })
class LoginLimitTest {

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Value("${local.server.port}")
	private int port;

	private int from(String site, HttpRequest.Builder request) throws Exception {
		return HttpClient.newHttpClient()
			.send(request.header("Sec-Fetch-Site", site).header("X-Forwarded-For", "198.51.100.7").build(),
					HttpResponse.BodyHandlers.ofString())
			.statusCode();
	}

	private HttpRequest.Builder to(String path) {
		return HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + path));
	}

	private HttpRequest.Builder wrongToken() {
		return to("/oauth/token").header("Content-Type", "application/x-www-form-urlencoded")
			.POST(HttpRequest.BodyPublishers.ofString("grant_type=refresh_token&client_id=made-up"));
	}

	@Test
	void 다른_웹사이트가_보내게_한_틀린_요청은_방문자의_주소를_막지_않는다() throws Exception {
		for (int i = 0; i < 4; i++) {
			assertThat(from("cross-site", to("/auth/google/callback?state=" + i))).isEqualTo(400);
			assertThat(from("cross-site", to("/invite/made-up-" + i))).isEqualTo(404);
			assertThat(from("cross-site", wrongToken())).isEqualTo(401);
		}
		// 같은 요청도 이 서버의 화면이나 주소창에서 보낸 것은 센다.
		assertThat(from("none", to("/auth/google/callback?state=x"))).isEqualTo(400);
		assertThat(from("none", to("/invite/made-up"))).isEqualTo(404);
		assertThat(from("same-origin", wrongToken())).isEqualTo(401);
		assertThat(from("none", to("/auth/google"))).isEqualTo(429);
	}

	@Test
	void 틀린_로그인과_세션과_초대_링크를_합쳐_세고_넘으면_429다() throws Exception {
		Browser signedIn = new Browser(this.port);
		signedIn.login("boss@garlic.test");
		assertThat(signedIn.get("/api/me").statusCode()).isEqualTo(200);
		Browser b = new Browser(this.port);
		assertThat(b.get("/auth/google/callback?code=x&state=made-up").statusCode()).isEqualTo(400);
		b.cookies.put(SessionService.COOKIE, "made-up-session");
		assertThat(b.get("/api/me").statusCode()).isEqualTo(401);
		b.cookies.clear();
		assertThat(b.get("/invite/made-up-invite").statusCode()).isEqualTo(404);

		HttpResponse<String> blocked = b.get("/auth/google");
		assertThat(blocked.statusCode()).isEqualTo(429);
		assertThat(blocked.headers().firstValue("Retry-After")).isPresent();
		assertThat(b.get("/api/me").statusCode()).isEqualTo(429);
		assertThat(b.get("/invite/anything").statusCode()).isEqualTo(429);
		assertThat(b.login("boss@garlic.test").statusCode()).isEqualTo(429);
		// 막힌 동안 모르는 세션 값을 보내도 받지 않는다.
		b.cookies.put(SessionService.COOKIE, "another-made-up-session");
		assertThat(b.get("/api/me").statusCode()).isEqualTo(429);
		b.cookies.clear();
		// 같은 곳이 막혀도 이미 로그인한 사람의 화면 요청은 받는다.
		assertThat(signedIn.get("/api/me").statusCode()).isEqualTo(200);
	}

}
