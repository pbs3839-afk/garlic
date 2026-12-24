package garlic.login.service;

import java.util.Base64;

import garlic.auth.Tokens;

/** PKCE(RFC 7636)의 S256 계산. */
public final class Pkce {

	private Pkce() {
	}

	/** code_verifier로 code_challenge를 만든다. */
	public static String challenge(String verifier) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(Tokens.sha256(verifier));
	}

}
