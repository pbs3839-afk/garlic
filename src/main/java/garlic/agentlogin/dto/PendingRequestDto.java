package garlic.agentlogin.dto;

public record PendingRequestDto(String source, String browserHash, String clientId, String clientName, String redirectUri, String state,
		String codeChallenge, String project, String scope, long createdAt, long expiresAt) {
}
