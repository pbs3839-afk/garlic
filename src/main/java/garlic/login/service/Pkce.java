package garlic.login.service;

import java.util.Base64;

import garlic.auth.Tokens;

public final class Pkce {

	private Pkce() {
	}

	public static String challenge(String verifier) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(Tokens.sha256(verifier));
	}

}
