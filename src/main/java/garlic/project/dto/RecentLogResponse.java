package garlic.project.dto;

public record RecentLogResponse(long id, String author, String agentRole, String tool, String summary, long createdAt) {
}
