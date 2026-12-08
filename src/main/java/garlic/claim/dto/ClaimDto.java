package garlic.claim.dto;

import java.util.List;

public record ClaimDto(long id, String owner, String role, String tool, String branch, String summary,
		List<String> areas, long createdAt, long expiresAt) {
}
