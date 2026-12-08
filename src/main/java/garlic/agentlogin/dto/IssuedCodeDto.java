package garlic.agentlogin.dto;

public record IssuedCodeDto(String clientId, String redirectUri, String codeChallenge, String project, long userId,
		String scope, long expiresAt) {
}
