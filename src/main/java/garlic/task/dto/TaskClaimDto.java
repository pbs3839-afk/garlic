package garlic.task.dto;

import java.util.List;

public record TaskClaimDto(long id, long taskId, String owner, String role, String tool, String branch,
		List<String> areas, long expiresAt) {
}
