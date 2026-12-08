package garlic.agentlogin.dto;

public record LiveAgentLoginDto(long id, String project, long userId, String name, String clientId, String scope,
		Long lastUsedAt) {
}
