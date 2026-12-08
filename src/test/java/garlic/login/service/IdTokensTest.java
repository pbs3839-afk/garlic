package garlic.login.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import garlic.login.dto.IdentityDto;
import org.junit.jupiter.api.Test;

class IdTokensTest {

	private final Clock clock = Clock.systemUTC();

	private final FakeProvider fake = new FakeProvider(this.clock);

	private final IdTokens idTokens = this.fake.idTokens();

	private Map<String, Object> claims() {
		long now = this.clock.millis() / 1000;
		Map<String, Object> claims = new LinkedHashMap<>();
		claims.put("iss", FakeProvider.ISSUER);
		claims.put("aud", FakeProvider.CLIENT_ID);
		claims.put("sub", "fake-sub-kim");
		claims.put("email", "Kim@Garlic.Test");
		claims.put("email_verified", true);
		claims.put("name", "김");
		claims.put("nonce", "test-nonce-1");
		claims.put("iat", now);
		claims.put("exp", now + 600);
		return claims;
	}

	private void refused(Map<String, Object> claims) {
		String token = this.fake.sign(claims);
		assertThatThrownBy(() -> this.idTokens.verify(token, "test-nonce-1")).isInstanceOf(IdTokens.Refused.class);
	}

	@Test
	void 맞는_토큰은_통과하고_메일은_소문자로_맞춘다() {
		IdentityDto identity =this.idTokens.verify(this.fake.sign(claims()), "test-nonce-1");

		assertThat(identity.subject()).isEqualTo("fake-sub-kim");
		assertThat(identity.email()).isEqualTo("kim@garlic.test");
		assertThat(identity.name()).isEqualTo("김");
	}

	@Test
	void 받는_곳이_여럿이면_azp가_우리_클라이언트여야_한다() {
		Map<String, Object> claims = claims();
		claims.put("aud", List.of(FakeProvider.CLIENT_ID, "other-client"));
		refused(claims);
		claims.put("azp", FakeProvider.CLIENT_ID);
		assertThat(this.idTokens.verify(this.fake.sign(claims), "test-nonce-1").subject()).isEqualTo("fake-sub-kim");
	}

	@Test
	void 발급자_받는_곳_nonce가_다르면_거절한다() {
		Map<String, Object> claims = claims();
		claims.put("iss", "https://accounts.example.test");
		refused(claims);

		claims = claims();
		claims.put("aud", "other-client");
		refused(claims);

		String token = this.fake.sign(claims());
		assertThatThrownBy(() -> this.idTokens.verify(token, "other-nonce")).isInstanceOf(IdTokens.Refused.class);
		assertThatThrownBy(() -> this.idTokens.verify(token, null)).isInstanceOf(IdTokens.Refused.class);
	}

	@Test
	void 만료됐거나_발급_시각이_미래면_거절한다() {
		long now = this.clock.millis() / 1000;
		Map<String, Object> claims = claims();
		claims.put("exp", now - 600);
		refused(claims);

		claims = claims();
		claims.put("iat", now + 3600);
		refused(claims);

		claims = claims();
		claims.remove("exp");
		refused(claims);
	}

	@Test
	void 확인되지_않은_메일과_빠진_값은_거절한다() {
		Map<String, Object> claims = claims();
		claims.put("email_verified", false);
		refused(claims);

		claims = claims();
		claims.remove("email_verified");
		refused(claims);

		claims = claims();
		claims.remove("sub");
		refused(claims);

		claims = claims();
		claims.put("email", "not-an-email");
		refused(claims);
	}

	@Test
	void 서명이_없거나_다른_방식이거나_고친_토큰은_거절한다() {
		Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
		String body = encoder.encodeToString(("{\"iss\":\"" + FakeProvider.ISSUER + "\",\"aud\":\"" + FakeProvider.CLIENT_ID
				+ "\",\"sub\":\"x\",\"email\":\"x@garlic.test\",\"email_verified\":true,\"nonce\":\"test-nonce-1\",\"iat\":"
				+ this.clock.millis() / 1000 + ",\"exp\":" + (this.clock.millis() / 1000 + 600) + "}")
			.getBytes(StandardCharsets.UTF_8));

		String none = encoder.encodeToString("{\"alg\":\"none\",\"kid\":\"fake-key-1\"}".getBytes(StandardCharsets.UTF_8))
				+ "." + body + ".";
		assertThatThrownBy(() -> this.idTokens.verify(none, "test-nonce-1")).isInstanceOf(IdTokens.Refused.class);

		String hs = this.fake.sign(Map.of("alg", "HS256", "kid", "fake-key-1"), claims());
		assertThatThrownBy(() -> this.idTokens.verify(hs, "test-nonce-1")).isInstanceOf(IdTokens.Refused.class);

		String unknownKid = this.fake.sign(Map.of("alg", "RS256", "kid", "other-key"), claims());
		assertThatThrownBy(() -> this.idTokens.verify(unknownKid, "test-nonce-1")).isInstanceOf(IdTokens.Refused.class);

		String good = this.fake.sign(claims());
		String[] parts = good.split("\\.");
		String tampered = parts[0] + "." + body + "." + parts[2];
		assertThatThrownBy(() -> this.idTokens.verify(tampered, "test-nonce-1")).isInstanceOf(IdTokens.Refused.class);

		String otherKey = new FakeProvider(this.clock).sign(claims());
		assertThatThrownBy(() -> this.idTokens.verify(otherKey, "test-nonce-1")).isInstanceOf(IdTokens.Refused.class);

		for (String broken : new String[] { "", "a.b", "a.b.c.d", "!!!.###.$$$", "x".repeat(20_000) }) {
			assertThatThrownBy(() -> this.idTokens.verify(broken, "test-nonce-1")).isInstanceOf(IdTokens.Refused.class);
		}
	}

	@Test
	void 돌아갈_주소는_이_서버_안의_주소만_받는다() {
		assertThat(LoginPages.safeNext("/p/game")).isEqualTo("/p/game");
		assertThat(LoginPages.safeNext("/p/game/review?x=1")).isEqualTo("/p/game/review?x=1");
		for (String bad : new String[] { null, "", "//evil.test", "https://evil.test", "/\\evil.test", "\\\\evil.test",
				"/p/../admin", "javascript:alert(1)", "/%2F%2Fevil.test", "/p/game\r\nSet-Cookie: x=1", "p/game" }) {
			assertThat(LoginPages.safeNext(bad)).as(String.valueOf(bad)).isEqualTo("/projects");
		}
	}

	@Test
	void 한글이_든_돌아갈_주소는_받고_경로를_바꾸는_인코딩은_거절한다() {
		for (String good : new String[] { "/p/game/items?q=%ED%95%9C%EA%B8%80", "/p/game?q=a%20b%26c",
				"/p/game/%ec%9e%91%ec%97%85" }) {
			assertThat(LoginPages.safeNext(good)).as(good).isEqualTo(good);
		}
		for (String bad : new String[] { "/p/%2e%2e/admin", "/p/%2E%2E/admin", "/p/.%2e/admin", "/%2fevil.test",
				"/%5Cevil.test", "/p/game%00", "/p/game%0D%0ASet-Cookie:%20x=1", "/p/game%1f", "/p/game%7F", "/p/game%",
				"/p/game%E", "/p/game%GG", "/p/game%%41" }) {
			assertThat(LoginPages.safeNext(bad)).as(bad).isEqualTo("/projects");
		}
	}

}
