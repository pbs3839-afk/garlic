package garlic.task.dto;

import java.util.List;

public record TaskResponse(long id, String title, String body, String role, String startOn, String dueOn, String status, String assignee,
		Long takenAt, String takenTool, String createdBy, String createdVia, String createdTool, long createdAt,
		long updatedAt, String closedBy, Long closedAt, List<TaskClaimResponse> claims, List<TaskLogResponse> logs) {
}
