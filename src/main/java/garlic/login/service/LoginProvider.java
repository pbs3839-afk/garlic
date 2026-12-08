package garlic.login.service;

public interface LoginProvider {

	String authorizeUrl(String state, String nonce, String codeChallenge, String redirectUri);

	String exchange(String code, String codeVerifier, String redirectUri);

	IdTokens idTokens();

	String name();

}
