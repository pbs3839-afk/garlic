package garlic.agentlogin.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

class OAuthRulesTest {

	private static final String ISSUER = "https://garlic.test";

	@Test
	void 받는_곳은_이_서버의_MCP_주소만_프로젝트로_읽는다() {
		assertThat(OAuthRules.projectOf(ISSUER, "https://garlic.test/p/game/mcp")).contains("game");
		assertThat(OAuthRules.projectOf(ISSUER, "https://garlic.test/p/game/mcp/")).isEmpty();
		assertThat(OAuthRules.projectOf(ISSUER, "https://garlic.test/p/Game/mcp")).isEmpty();
		assertThat(OAuthRules.projectOf(ISSUER, "https://garlic.test/p/game/admin/mcp")).isEmpty();
		assertThat(OAuthRules.projectOf(ISSUER, "https://garlic.test.evil/p/game/mcp")).isEmpty();
		assertThat(OAuthRules.projectOf(ISSUER, "https://evil.test/p/game/mcp")).isEmpty();
		assertThat(OAuthRules.projectOf(ISSUER, null)).isEmpty();
	}

	@Test
	void 돌아갈_주소는_이_컴퓨터의_http_주소만_받는다() {
		assertThat(OAuthRules.loopbackRedirect("http://localhost:53682/callback")).isTrue();
		assertThat(OAuthRules.loopbackRedirect("http://127.0.0.1/callback")).isTrue();
		assertThat(OAuthRules.loopbackRedirect("http://[::1]:8080/oauth/callback")).isTrue();
		assertThat(OAuthRules.loopbackRedirect("http://localhost:53682/callback?x=1")).isFalse();
		assertThat(OAuthRules.loopbackRedirect("https://localhost/callback")).isFalse();
		assertThat(OAuthRules.loopbackRedirect("http://localhost.evil.test/callback")).isFalse();
		assertThat(OAuthRules.loopbackRedirect("http://evil.test@localhost/callback")).isFalse();
		assertThat(OAuthRules.loopbackRedirect("http://localhost/callback#x")).isFalse();
		assertThat(OAuthRules.loopbackRedirect("http://localhost")).isFalse();
		assertThat(OAuthRules.loopbackRedirect("http://localhost/a\\b")).isFalse();
		assertThat(OAuthRules.loopbackRedirect("javascript:alert(1)")).isFalse();
		assertThat(OAuthRules.loopbackRedirect("http://localhost/" + "a".repeat(200))).isFalse();
	}

	@Test
	void 이_컴퓨터_밖은_Claude와_Cursor_클라우드의_정해진_주소만_받는다() {
		String cursor = "https://www.cursor.com/agents/mcp/oauth/callback";
		assertThat(OAuthRules.allowedRedirect(cursor)).isTrue();
		assertThat(OAuthRules.allowedRedirect("http://localhost:8787/callback")).isTrue();
		assertThat(OAuthRules.allowedRedirect(cursor + "/")).isFalse();
		assertThat(OAuthRules.allowedRedirect(cursor + "?x=1")).isFalse();
		assertThat(OAuthRules.allowedRedirect("https://WWW.cursor.com/agents/mcp/oauth/callback")).isFalse();
		assertThat(OAuthRules.allowedRedirect("https://evil.example/callback")).isFalse();
		assertThat(OAuthRules.allowedRedirect(null)).isFalse();
		assertThat(OAuthRules.allowedRedirect("https://claude.ai/api/mcp/auth_callback")).isTrue();
		assertThat(OAuthRules.allowedRedirect("https://claude.com/api/mcp/auth_callback")).isTrue();
		assertThat(OAuthRules.allowedRedirect("https://claude.ai/api/mcp/auth_callback/")).isFalse();
		assertThat(OAuthRules.allowedRedirect("https://www.claude.ai/api/mcp/auth_callback")).isFalse();
		assertThat(OAuthRules.allowedRedirect("http://claude.ai/api/mcp/auth_callback")).isFalse();
		assertThat(HostedService.ofRedirect("https://claude.com/api/mcp/auth_callback")).contains(HostedService.CLAUDE);
		assertThat(HostedService.ofRedirect(cursor)).contains(HostedService.CURSOR);
		assertThat(HostedService.ofRedirect("http://localhost:8787/callback")).isEmpty();
		assertThat(OAuthRules.redirectMatches(cursor, cursor)).isTrue();
		assertThat(OAuthRules.redirectMatches(cursor, "https://www.cursor.com:443/agents/mcp/oauth/callback")).isFalse();
	}

	@Test
	void 이_컴퓨터의_주소는_포트만_달라도_맞는다() {
		assertThat(OAuthRules.redirectMatches("http://localhost/callback", "http://localhost:61000/callback")).isTrue();
		assertThat(OAuthRules.redirectMatches("http://localhost:1/callback", "http://localhost:2/callback")).isTrue();
		assertThat(OAuthRules.redirectMatches("http://localhost/callback", "http://127.0.0.1/callback")).isFalse();
		assertThat(OAuthRules.redirectMatches("http://localhost/callback", "http://localhost/callback2")).isFalse();
		assertThat(OAuthRules.redirectMatches("http://localhost/callback", "https://evil.test/callback")).isFalse();
	}

	@Test
	void 보낸_곳은_IPv6를_64비트로_묶는다() {
		assertThat(OAuthRules.sourceKey("203.0.113.7")).isEqualTo("203.0.113.7");
		assertThat(OAuthRules.sourceKey("2001:db8:1:2:aaaa::1")).isEqualTo(OAuthRules.sourceKey("2001:db8:1:2:bbbb::9"));
		assertThat(OAuthRules.sourceKey("2001:db8:1:2::1")).isNotEqualTo(OAuthRules.sourceKey("2001:db8:1:3::1"));
	}

	@Test
	void 이름의_제어_글자와_보이지_않는_글자를_지운다() {
		assertThat(OAuthRules.cleanName("\u202Eedoc edualC")).isEqualTo("edoc edualC");
		assertThat(OAuthRules.cleanName("Claude\u200B\u200DCode\t\n")).isEqualTo("Claude Code");
		assertThat(OAuthRules.cleanName("\u200B ")).isNull();
	}

	@Test
	void 범위는_mcp와_claims만_받는다() {
		assertThat(OAuthRules.scope(null)).contains("mcp");
		assertThat(OAuthRules.scope("mcp offline_access")).contains("mcp");
		assertThat(OAuthRules.scope("claims")).contains("claims");
		assertThat(OAuthRules.scope("claims mcp")).contains("mcp");
		assertThat(OAuthRules.scope("admin")).isEqualTo(Optional.empty());
		assertThat(OAuthRules.scope("mcp admin")).isEqualTo(Optional.empty());
	}

	@Test
	void PKCE_S256은_RFC_7636의_보기와_같다() {
		String verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
		String challenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";
		assertThat(OAuthRules.challenge(challenge)).isTrue();
		assertThat(OAuthRules.verifierMatches(verifier, challenge)).isTrue();
		assertThat(OAuthRules.verifierMatches(verifier + "x", challenge)).isFalse();
		assertThat(OAuthRules.verifierMatches("short", challenge)).isFalse();
	}

	@Test
	void 돌아갈_주소에_값을_붙인다() {
		Map<String, String> params = new LinkedHashMap<>();
		params.put("code", "a b");
		params.put("state", null);
		params.put("iss", ISSUER);
		assertThat(OAuthRules.withParams("http://localhost/cb", params))
			.isEqualTo("http://localhost/cb?code=a+b&iss=https%3A%2F%2Fgarlic.test");
		assertThat(OAuthRules.withParams("http://localhost/cb?x=1", Map.of("code", "c")))
			.isEqualTo("http://localhost/cb?x=1&code=c");
	}

}
