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
		if (secret == null || signature == null || !signature.startsWith(PREFIX)) {
			return false;
		}
		byte[] expected = sign(secret, (body == null) ? new byte[0] : body).getBytes(StandardCharsets.US_ASCII);
		return MessageDigest.isEqual(expected, signature.getBytes(StandardCharsets.US_ASCII));
	}

}
