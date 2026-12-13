package garlic.login.controller;

import static org.assertj.core.api.Assertions.assertThat;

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
		properties = { "garlic.login.fake=true", "garlic.auth.limit.max-failures=3" })
class LoginLimitTest {

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Value("${local.server.port}")
	private int port;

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
