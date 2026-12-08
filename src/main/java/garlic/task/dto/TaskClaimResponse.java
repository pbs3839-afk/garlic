package garlic.task.dto;

import java.util.List;

public record TaskClaimResponse(long id, String owner, String role, String tool, String branch, List<String> areas,
		long expiresAt) {
}
