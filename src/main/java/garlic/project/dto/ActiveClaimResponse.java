package garlic.project.dto;

import java.util.List;

public record ActiveClaimResponse(long id, String owner, String role, String tool, List<String> areas, long expiresAt,
		Long taskId, String taskTitle) {
}
