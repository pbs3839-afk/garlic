package garlic.agentlogin.dto;

public record AgentLoginRowDto(long id, long userId, String person, String clientName, String scope, long createdAt,
		Long lastUsedAt, long endsAt) {
}
