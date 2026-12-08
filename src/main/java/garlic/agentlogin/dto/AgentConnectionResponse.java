package garlic.agentlogin.dto;

public record AgentConnectionResponse(long id, String person, boolean mine, String clientName, String scope, long createdAt,
		Long lastUsedAt, long endsAt) {
}
