package garlic.login.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.Map;

import garlic.TestDb;
import garlic.auth.Tokens;
import garlic.login.service.FakeProvider;
import garlic.login.service.SessionService;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = { "garlic.login.fake=true" })
class LoginFlowTest {

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	private Browser browser() {
		return new Browser(this.port);
	}

	@Test
	void 처음부터_끝까지_로그인하면_세션_쿠키를_받고_돌아갈_주소로_간다() throws Exception {
		Browser b = browser();
		HttpResponse<String> start = b.get("/auth/google?next=/p/game");
		assertThat(start.statusCode()).isEqualTo(302);
		String to = Browser.location(start);
		Map<String, String> query = Browser.query(to);
		assertThat(to).startsWith(FakeProvider.AUTHORIZE + "?");
		assertThat(query.get("state")).hasSize(43);
		assertThat(query.get("nonce")).hasSize(43);
		assertThat(query.get("code_challenge")).hasSize(43);
		assertThat(query.get("redirect_uri")).isEqualTo(b.origin() + "/auth/google/callback");
		assertThat(b.lastSetCookies).anySatisfy(c -> assertThat(c).startsWith(SessionService.LOGIN_COOKIE + "=")
			.contains("HttpOnly").contains("Secure").contains("SameSite=Lax").contains("Path=/"));

		HttpResponse<String> done = b.login("boss@garlic.test", "보스", true, "/p/game");
		assertThat(done.statusCode()).isEqualTo(302);
		assertThat(Browser.location(done)).isEqualTo("/p/game");
		String session = b.cookies.get(SessionService.COOKIE);
		assertThat(session).hasSize(43);
		assertThat(b.cookies).doesNotContainKey(SessionService.LOGIN_COOKIE);

		JsonNode me = b.json(b.get("/api/me"));
		assertThat(me.get("me").get("email").asString()).isEqualTo("boss@garlic.test");
		assertThat(me.get("me").get("name").asString()).isEqualTo("보스");
		assertThat(me.get("spaces")).hasSize(1);
		assertThat(me.get("spaces").get(0).get("kind").asString()).isEqualTo("personal");
		assertThat(me.get("csrf").asString()).isNotBlank().isNotEqualTo(session);

		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM login_sessions WHERE token_hash = ?", Integer.class,
				Tokens.hash(session))).isEqualTo(1);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM login_sessions WHERE token_hash = ?", Integer.class,
				session)).isZero();
	}

	@Test
	void 로그인할_때마다_새_세션_값을_만들어_미리_심은_값은_쓸모가_없다() throws Exception {
		Browser b = browser();
		b.cookies.put(SessionService.COOKIE, "attacker-planted-session-value-0000000000000");
		b.login("boss@garlic.test");
		String first = b.cookies.get(SessionService.COOKIE);
		assertThat(first).isNotEqualTo("attacker-planted-session-value-0000000000000");

		Browser again = browser();
		again.login("boss@garlic.test");
		assertThat(again.cookies.get(SessionService.COOKIE)).isNotEqualTo(first);
	}

	@Test
	void 로그인을_시작하지_않은_브라우저로_돌아오면_받지_않는다() throws Exception {
		Browser victim = browser();
		HttpResponse<String> start = victim.get("/auth/google");
		Map<String, String> fields = new LinkedHashMap<>(Browser.query(Browser.location(start)));
		fields.remove("client_id");
		fields.put("email", "boss@garlic.test");
		fields.put("verified", "true");
		String callback = Browser.path(Browser.location(victim.form(FakeProvider.AUTHORIZE, fields)));

		Browser other = browser();
		HttpResponse<String> back = other.get(callback);
		assertThat(back.statusCode()).isEqualTo(400);
		assertThat(other.cookies).doesNotContainKey(SessionService.COOKIE);
		assertThat(back.body()).contains("로그인은 시작한 브라우저에서 마쳐야 해요");

		HttpResponse<String> replay = victim.get(callback);
		assertThat(replay.statusCode()).isEqualTo(400);
		assertThat(victim.cookies).doesNotContainKey(SessionService.COOKIE);
	}

	@Test
	void 모르는_state와_빠진_코드는_받지_않는다() throws Exception {
		Browser b = browser();
		b.get("/auth/google");
		assertThat(b.get("/auth/google/callback?code=x&state=made-up-state").statusCode()).isEqualTo(400);
		assertThat(b.get("/auth/google/callback").statusCode()).isEqualTo(400);
		assertThat(b.cookies).doesNotContainKey(SessionService.COOKIE);
	}

	@Test
	void 구글_화면에서_취소하면_로그인하지_않는다() throws Exception {
		Browser b = browser();
		HttpResponse<String> start = b.get("/auth/google");
		String state = Browser.query(Browser.location(start)).get("state");
		HttpResponse<String> back = b.get("/auth/google/callback?error=access_denied&state=" + state);
		assertThat(back.statusCode()).isEqualTo(400);
		assertThat(b.cookies).doesNotContainKey(SessionService.COOKIE);
	}

	@Test
	void 확인되지_않은_메일은_계정을_만들지_않고_처음_온_메일은_계정과_개인_공간이_생긴다() throws Exception {
		Browser unverified = browser();
		assertThat(unverified.login("boss@garlic.test", "보스", false, null).statusCode()).isEqualTo(400);
		assertThat(unverified.cookies).doesNotContainKey(SessionService.COOKIE);

		Browser stranger = browser();
		HttpResponse<String> back = stranger.login("stranger@garlic.test");
		assertThat(back.statusCode()).isEqualTo(302);
		assertThat(stranger.cookies).containsKey(SessionService.COOKIE);
		JsonNode me = stranger.json(stranger.get("/api/me"));
		assertThat(me.get("me").get("email").asString()).isEqualTo("stranger@garlic.test");
		assertThat(me.get("spaces")).hasSize(1);
		assertThat(me.get("projects")).isEmpty();
		assertThat(me.has("canCreate")).isFalse();
	}

	@Test
	void 들이지_않은_로그인은_로그인_화면으로_보내고_이유는_시작한_브라우저에_한_번만_준다() throws Exception {
		this.jdbc.update("INSERT INTO users(email,name,created_at,updated_at) VALUES ('taken@garlic.test','다른 계정',1000,1000)");
		this.jdbc.update("INSERT INTO user_google_accounts(user_id,google_sub,created_at) "
				+ "SELECT id,'test-sub-someone-else',1000 FROM users WHERE email = 'taken@garlic.test'");
		Browser stranger = browser();
		HttpResponse<String> back = stranger.login("taken@garlic.test");
		assertThat(back.statusCode()).isEqualTo(302);
		assertThat(Browser.location(back)).isEqualTo("/login?refused=1");
		assertThat(stranger.cookies).containsKey(SessionService.LOGIN_COOKIE).doesNotContainKey(SessionService.COOKIE);

		Browser other = browser();
		assertThat(other.get("/auth/refusal").statusCode()).isEqualTo(204);
		other.cookies.put(SessionService.LOGIN_COOKIE, "made-up-login-cookie");
		assertThat(other.get("/auth/refusal").statusCode()).isEqualTo(204);

		String loginCookie = stranger.cookies.get(SessionService.LOGIN_COOKIE);
		HttpResponse<String> refusal = stranger.get("/auth/refusal");
		assertThat(refusal.statusCode()).isEqualTo(200);
		assertThat(refusal.headers().firstValue("Cache-Control")).hasValue("no-store");
		JsonNode body = stranger.json(refusal);
		assertThat(body.get("error").asString()).isEqualTo("email_taken");
		assertThat(body.get("message").asString()).contains("다른 구글 계정에 이어져 있어요");
		assertThat(stranger.cookies).doesNotContainKey(SessionService.LOGIN_COOKIE);

		stranger.cookies.put(SessionService.LOGIN_COOKIE, loginCookie);
		assertThat(stranger.get("/auth/refusal").statusCode()).isEqualTo(204);
	}

	@Test
	void 한글이_든_주소로_로그인하면_그_주소로_돌아간다() throws Exception {
		String next = "/p/game/items?q=%ED%95%9C%EA%B8%80";
		HttpResponse<String> done = browser().login("boss@garlic.test", "보스", true, next);
		assertThat(Browser.location(done)).isEqualTo(next);
	}

	@Test
	void 다른_사이트로_돌려보내는_주소는_버린다() throws Exception {
		for (String next : new String[] { "//evil.test/x", "https://evil.test", "/\\evil.test", "/p/../x",
				"/p/%2e%2e/x", "/%2F%2Fevil.test" }) {
			Browser b = browser();
			HttpResponse<String> done = b.login("boss@garlic.test", "보스", true, next);
			assertThat(Browser.location(done)).as(next).isEqualTo("/projects");
		}
	}

	@Test
	void 세션이_없으면_내_정보만_빈_답이고_틀리면_401이며_로그아웃하면_바로_끝난다() throws Exception {
		Browser none = browser();
		HttpResponse<String> anonymous = none.get("/api/me");
		assertThat(anonymous.statusCode()).isEqualTo(204);
		assertThat(anonymous.body()).isEmpty();
		assertThat(anonymous.headers().firstValue("Cache-Control")).hasValue("no-store");
		assertThat(none.json(none.get("/api/templates")).get("error").asString()).isEqualTo("login_required");
		assertThat(none.post("/api/me", null).statusCode()).isEqualTo(401);

		Browser garbage = browser();
		garbage.cookies.put(SessionService.COOKIE, "not-a-real-session");
		assertThat(garbage.get("/api/me").statusCode()).isEqualTo(401);

		Browser b = browser();
		b.login("boss@garlic.test");
		String session = b.cookies.get(SessionService.COOKIE);
		assertThat(b.get("/api/me").statusCode()).isEqualTo(200);
		assertThat(b.postWith("/auth/logout", null, "https://evil.test", null).statusCode()).isEqualTo(403);
		assertThat(b.post("/auth/logout", null).statusCode()).isEqualTo(204);
		assertThat(b.cookies).doesNotContainKey(SessionService.COOKIE);

		Browser stolen = browser();
		stolen.cookies.put(SessionService.COOKIE, session);
		assertThat(stolen.get("/api/me").statusCode()).isEqualTo(401);
	}

	@Test
	void 바꾸는_요청은_Origin과_CSRF_헤더가_맞아야_한다() throws Exception {
		Browser b = browser();
		b.login("boss@garlic.test");
		Map<String, String> body = Map.of("key", "csrf-check", "label", "CSRF 확인");

		assertThat(b.postWith("/api/projects", body, b.origin(), null).statusCode()).isEqualTo(403);
		assertThat(b.postWith("/api/projects", body, b.origin(), "wrong-csrf").statusCode()).isEqualTo(403);
		assertThat(b.postWith("/api/projects", body, "https://evil.test", b.csrf).statusCode()).isEqualTo(403);
		assertThat(b.postWith("/api/projects", body, null, b.csrf).statusCode()).isEqualTo(403);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM projects WHERE `key` = 'csrf-check'", Integer.class))
			.isZero();

		assertThat(b.post("/api/projects", body).statusCode()).isEqualTo(200);
	}

	@Test
	void 가짜_로그인_화면은_이_서버의_돌아오기_주소만_받는다() throws Exception {
		Browser b = browser();
		assertThat(b.get(FakeProvider.AUTHORIZE + "?redirect_uri=https://evil.test/cb&state=s").statusCode())
			.isEqualTo(404);
		HttpResponse<String> post = b.form(FakeProvider.AUTHORIZE,
				Map.of("redirect_uri", "https://evil.test/cb", "email", "boss@garlic.test", "state", "s"));
		assertThat(post.statusCode()).isEqualTo(404);
	}

	@Test
	void 응답에_세션_값이_실리지_않는다() throws Exception {
		Browser b = browser();
		b.login("boss@garlic.test");
		String session = b.cookies.get(SessionService.COOKIE);
		HttpResponse<String> me = b.get("/api/me");
		assertThat(me.body()).doesNotContain(session).doesNotContain(Tokens.hash(session));
		assertThat(me.headers().firstValue("Cache-Control")).hasValue("no-store");
		assertThat(me.headers().firstValue("Content-Security-Policy")).hasValueSatisfying(v -> assertThat(v).startsWith("default-src 'self'"));
		assertThat(b.get("/auth/google").headers().firstValue("Cache-Control")).hasValue("no-store");
	}

}
