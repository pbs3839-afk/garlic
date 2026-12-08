package garlic.agentlogin.dto;

public record HeldAgentLoginDto(long id, String project, long userId, String clientId, String scope, long refreshExpiresAt,
		long endsAt, boolean revoked) {
}
