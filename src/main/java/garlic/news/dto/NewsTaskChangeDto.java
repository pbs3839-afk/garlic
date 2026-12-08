package garlic.news.dto;

public record NewsTaskChangeDto(long id, long taskId, String change, String changedBy, long changedAt, String title,
		String role, String assignee) {
}
