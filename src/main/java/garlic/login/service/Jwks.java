package garlic.login.service;

import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class Jwks {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private Jwks() {
	}

	static Map<String, RSAPublicKey> parse(String body) {
		Map<String, RSAPublicKey> keys = new HashMap<>();
		JsonNode list = JSON.readTree(body).get("keys");
		if (list == null || !list.isArray()) {
			return keys;
		}
		for (int i = 0; i < list.size(); i++) {
			JsonNode key = list.get(i);
			if (!"RSA".equals(text(key, "kty")) || text(key, "kid") == null) {
				continue;
			}
			String alg = text(key, "alg");
			String use = text(key, "use");
			if ((alg != null && !"RS256".equals(alg)) || (use != null && !"sig".equals(use))) {
				continue;
			}
			try {
				BigInteger n = new BigInteger(1, Base64.getUrlDecoder().decode(text(key, "n")));
				BigInteger e = new BigInteger(1, Base64.getUrlDecoder().decode(text(key, "e")));
				if (n.bitLength() < 2048) {
					continue;
				}
				keys.put(text(key, "kid"),
						(RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(n, e)));
			}
			catch (IllegalArgumentException | NullPointerException | GeneralSecurityException e) {
			}
		}
		return keys;
	}

	static String of(String kid, RSAPublicKey key) {
		Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
		return "{\"keys\":[{\"kty\":\"RSA\",\"alg\":\"RS256\",\"use\":\"sig\",\"kid\":\"" + kid + "\",\"n\":\""
				+ encoder.encodeToString(unsigned(key.getModulus())) + "\",\"e\":\""
				+ encoder.encodeToString(unsigned(key.getPublicExponent())) + "\"}]}";
	}

	private static byte[] unsigned(BigInteger value) {
		byte[] bytes = value.toByteArray();
		if (bytes.length > 1 && bytes[0] == 0) {
			return Arrays.copyOfRange(bytes, 1, bytes.length);
		}
		return bytes;
	}

	private static String text(JsonNode node, String field) {
		JsonNode value = node.get(field);
		return (value != null && value.isString()) ? value.asString() : null;
	}

}
