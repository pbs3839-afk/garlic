package garlic.login.dto;

public record PendingLoginDto(String source, String browserHash, String nonce, String codeVerifier, String next,
		String redirectUri, long expiresAt) {
}
