package garlic.login.service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import garlic.auth.Tokens;
import tools.jackson.databind.json.JsonMapper;

public final class FakeProvider implements LoginProvider {

	public static final String ISSUER = "https://fake-login.garlic.test";

	public static final String CLIENT_ID = "fake-client-id";

	public static final String AUTHORIZE = "/auth/fake/authorize";

	private static final String KID = "fake-key-1";

	private static final long CODE_LIFE = 5 * 60 * 1000L;

	private record Grant(String email, String name, boolean verified, String nonce, String challenge,
			String redirectUri, long expiresAt) {
	}

	private final KeyPair keys;

	private final Clock clock;

	private final IdTokens idTokens;

	private final Map<String, Grant> codes = new ConcurrentHashMap<>();

	private final JsonMapper json = JsonMapper.builder().build();

	public FakeProvider(Clock clock) {
		try {
			KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
			generator.initialize(2048);
			this.keys = generator.generateKeyPair();
		}
		catch (GeneralSecurityException e) {
			throw new IllegalStateException("가짜 로그인의 키를 만들지 못했다.", e);
		}
		this.clock = clock;
		RSAPublicKey publicKey = (RSAPublicKey) this.keys.getPublic();
		Map<String, RSAPublicKey> known = Jwks.parse(Jwks.of(KID, publicKey));
		this.idTokens = new IdTokens(Set.of(ISSUER), CLIENT_ID, kid -> Optional.ofNullable(known.get(kid)), clock);
	}

	@Override
	public String authorizeUrl(String state, String nonce, String codeChallenge, String redirectUri) {
		Map<String, String> query = new LinkedHashMap<>();
		query.put("client_id", CLIENT_ID);
		query.put("redirect_uri", redirectUri);
		query.put("state", state);
		query.put("nonce", nonce);
		query.put("code_challenge", codeChallenge);
		return AUTHORIZE + "?" + GoogleProvider.form(query);
	}

	public String grant(String email, String name, boolean verified, String nonce, String challenge, String redirectUri) {
		String code = Tokens.random();
		this.codes.put(code, new Grant(email, name, verified, nonce, challenge, redirectUri,
				this.clock.millis() + CODE_LIFE));
		return code;
	}

	@Override
	public String exchange(String code, String codeVerifier, String redirectUri) {
		Grant grant = (code == null) ? null : this.codes.remove(code);
		if (grant == null || grant.expiresAt() < this.clock.millis()) {
			throw new IdTokens.Refused("가짜 제공자가 모르는 코드다");
		}
		if (!grant.redirectUri().equals(redirectUri)) {
			throw new IdTokens.Refused("되돌아갈 주소가 다르다");
		}
		if (codeVerifier == null || !grant.challenge().equals(Pkce.challenge(codeVerifier))) {
			throw new IdTokens.Refused("PKCE가 맞지 않는다");
		}
		long now = this.clock.millis() / 1000;
		Map<String, Object> claims = new LinkedHashMap<>();
		claims.put("iss", ISSUER);
		claims.put("aud", CLIENT_ID);
		claims.put("sub", subject(grant.email()));
		claims.put("email", grant.email());
		claims.put("email_verified", grant.verified());
		claims.put("name", grant.name());
		claims.put("nonce", grant.nonce());
		claims.put("iat", now);
		claims.put("exp", now + 600);
		return sign(claims);
	}

	public String sign(Map<String, Object> claims) {
		return sign(Map.of("alg", "RS256", "kid", KID, "typ", "JWT"), claims);
	}

	public String sign(Map<String, Object> header, Map<String, Object> claims) {
		Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
		String head = encoder.encodeToString(this.json.writeValueAsBytes(header));
		String body = encoder.encodeToString(this.json.writeValueAsBytes(claims));
		try {
			Signature signer = Signature.getInstance("SHA256withRSA");
			signer.initSign(this.keys.getPrivate());
			signer.update((head + "." + body).getBytes(StandardCharsets.US_ASCII));
			return head + "." + body + "." + encoder.encodeToString(signer.sign());
		}
		catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

	@Override
	public IdTokens idTokens() {
		return this.idTokens;
	}

	@Override
	public String name() {
		return "fake";
	}

	public static String subject(String email) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(email.getBytes(StandardCharsets.UTF_8));
			return "fake-" + HexFormat.of().formatHex(digest, 0, 12);
		}
		catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

}
