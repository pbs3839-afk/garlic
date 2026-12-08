package garlic.member.dto;

public record AgentTokenDto(long id, long userId, String name, String label, String status, long createdAt,
		Long lastUsedAt) {
}
