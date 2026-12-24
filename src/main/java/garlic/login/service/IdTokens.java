package garlic.login.service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import garlic.login.dto.IdentityDto;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 로그인 제공자가 준 id_token의 서명과 내용을 확인한다. 하나라도 어긋나면 {@link Refused}를 던진다. */
public final class IdTokens {

	public static final class Refused extends RuntimeException {

		public Refused(String reason) {
			super(reason);
		}

	}

	private static final long SKEW_SECONDS = 120;

	private static final int MAX_LENGTH = 16 * 1024;

	private final Set<String> issuers;

	private final String clientId;

	private final Function<String, Optional<RSAPublicKey>> keys;

	private final Clock clock;

	private final JsonMapper json = JsonMapper.builder().build();

	public IdTokens(Set<String> issuers, String clientId, Function<String, Optional<RSAPublicKey>> keys, Clock clock) {
		this.issuers = Set.copyOf(issuers);
		this.clientId = clientId;
		this.keys = keys;
		this.clock = clock;
	}

	/**
	 * id_token을 확인하고 신원을 꺼낸다.
	 *
	 * @param idToken 제공자가 준 토큰
	 * @param expectedNonce 로그인을 시작할 때 만든 nonce
	 * @return 사람 번호(sub), 소문자로 바꾼 메일, 이름
	 * @throws Refused 모양, 서명, 발급자, 받는 곳, 시각, nonce, 메일 확인 가운데 하나라도 틀렸을 때
	 */
	public IdentityDto verify(String idToken, String expectedNonce) {
		if (idToken == null || idToken.isEmpty() || idToken.length() > MAX_LENGTH) {
			throw new Refused("id_token이 없거나 너무 길다");
		}
		String[] parts = idToken.split("\\.", -1);
		if (parts.length != 3) {
			throw new Refused("id_token의 모양이 틀렸다");
		}
		// 서명: RS256과 아는 키만 받는다
		JsonNode header = decode(parts[0], "머리");
		if (!"RS256".equals(text(header, "alg"))) {
			throw new Refused("서명 방식이 RS256이 아니다");
		}
		String kid = text(header, "kid");
		if (kid == null) {
			throw new Refused("서명 키 번호(kid)가 없다");
		}
		RSAPublicKey key = this.keys.apply(kid).orElseThrow(() -> new Refused("모르는 서명 키다"));
		if (!signed(parts, key)) {
			throw new Refused("서명이 맞지 않는다");
		}

		JsonNode claims = decode(parts[1], "본문");
		// 발급자와 받는 곳
		String issuer = text(claims, "iss");
		if (issuer == null || !this.issuers.contains(issuer)) {
			throw new Refused("발급자가 다르다");
		}
		List<String> audience = audience(claims);
		if (!audience.contains(this.clientId)) {
			throw new Refused("받는 곳이 우리 클라이언트가 아니다");
		}
		if (audience.size() > 1 && !this.clientId.equals(text(claims, "azp"))) {
			throw new Refused("받는 곳이 여럿인데 azp가 우리 클라이언트가 아니다");
		}
		// 시각. 시계 차이를 2분까지 봐준다
		long now = this.clock.millis() / 1000;
		JsonNode exp = claims.get("exp");
		if (exp == null || !exp.isNumber() || exp.asLong() + SKEW_SECONDS < now) {
			throw new Refused("만료됐다");
		}
		JsonNode iat = claims.get("iat");
		if (iat == null || !iat.isNumber() || iat.asLong() - SKEW_SECONDS > now) {
			throw new Refused("발급 시각이 미래다");
		}
		// 이 로그인에서 시작한 토큰인지
		String nonce = text(claims, "nonce");
		if (expectedNonce == null || nonce == null || !constantEquals(nonce, expectedNonce)) {
			throw new Refused("nonce가 다르다");
		}
		// 확인된 메일만 받는다
		JsonNode verified = claims.get("email_verified");
		boolean emailVerified = verified != null
				&& (verified.isBoolean() ? verified.asBoolean() : "true".equals(verified.asString()));
		if (!emailVerified) {
			throw new Refused("메일이 확인되지 않았다");
		}
		String subject = text(claims, "sub");
		String email = text(claims, "email");
		if (subject == null || subject.isEmpty() || subject.length() > 255) {
			throw new Refused("sub가 없다");
		}
		if (email == null || email.length() > 320 || !email.matches("^[^@\\s]+@[^@\\s]+$")) {
			throw new Refused("메일이 없거나 모양이 틀렸다");
		}
		String name = text(claims, "name");
		return new IdentityDto(subject, email.toLowerCase(Locale.ROOT), name);
	}

	private static boolean signed(String[] parts, RSAPublicKey key) {
		try {
			byte[] signature = Base64.getUrlDecoder().decode(parts[2]);
			Signature verifier = Signature.getInstance("SHA256withRSA");
			verifier.initVerify(key);
			verifier.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
			return verifier.verify(signature);
		}
		catch (IllegalArgumentException | GeneralSecurityException e) {
			return false;
		}
	}

	private JsonNode decode(String part, String what) {
		try {
			JsonNode node = this.json.readTree(Base64.getUrlDecoder().decode(part));
			if (node == null || !node.isObject()) {
				throw new Refused(what + "이 JSON 객체가 아니다");
			}
			return node;
		}
		catch (IllegalArgumentException | tools.jackson.core.JacksonException e) {
			throw new Refused(what + "을 읽지 못했다");
		}
	}

	private static List<String> audience(JsonNode claims) {
		JsonNode aud = claims.get("aud");
		if (aud == null) {
			return List.of();
		}
		if (aud.isString()) {
			return List.of(aud.asString());
		}
		if (aud.isArray()) {
			List<String> list = new ArrayList<>();
			for (int i = 0; i < aud.size(); i++) {
				if (aud.get(i).isString()) {
					list.add(aud.get(i).asString());
				}
			}
			return list;
		}
		return List.of();
	}

	private static String text(JsonNode node, String field) {
		JsonNode value = node.get(field);
		return (value != null && value.isString()) ? value.asString() : null;
	}

	/** 두 글이 같은지 본다. 걸리는 시간으로 어디까지 맞았는지 알 수 없게 비교한다. */
	public static boolean constantEquals(String a, String b) {
		return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
	}

}
