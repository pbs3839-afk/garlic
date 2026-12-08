package garlic.task.dto;

public record TaskLogDto(long id, long taskId, String author, String agentRole, String tool, String summary,
		long createdAt) {
}
