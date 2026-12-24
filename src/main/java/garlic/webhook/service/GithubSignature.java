package garlic.webhook.service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** GitHub 웹훅의 X-Hub-Signature-256(sha256=본문의 HMAC-SHA256 16진수)을 확인한다. */
public final class GithubSignature {

	private static final String PREFIX = "sha256=";

	private GithubSignature() {
	}

	/** 본문을 비밀값으로 서명한 "sha256=..." 값. GitHub가 헤더에 넣는 것과 같은 모양이다. */
	public static String sign(String secret, byte[] body) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			return PREFIX + HexFormat.of().formatHex(mac.doFinal(body));
		}
		catch (GeneralSecurityException e) {
			throw new IllegalStateException("HmacSHA256을 쓸 수 없다", e);
		}
	}

	/** 서명이 맞으면 true. 비교는 걸린 시간으로 값을 짐작하지 못하게 한다. */
	public static boolean valid(String secret, byte[] body, String signature) {
		// 비밀값이나 서명이 없거나 sha256= 모양이 아니면 바로 거절한다
		if (secret == null || signature == null || !signature.startsWith(PREFIX)) {
			return false;
		}

		// 같은 본문을 서명해 받은 값과 비교한다. 본문이 비었으면 빈 바이트로 서명한다
		byte[] expected = sign(secret, (body == null) ? new byte[0] : body).getBytes(StandardCharsets.US_ASCII);
		return MessageDigest.isEqual(expected, signature.getBytes(StandardCharsets.US_ASCII));
	}

}
