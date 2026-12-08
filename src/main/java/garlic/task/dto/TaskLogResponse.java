package garlic.task.dto;

public record TaskLogResponse(long id, String author, String agentRole, String tool, String summary, long createdAt) {
}
