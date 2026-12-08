package garlic.brief.dto;

import java.util.List;

public record BriefHandoffDto(long id, String author, String agentRole, String summary, String handoffNote, String branch,
		String pr, long createdAt, List<Long> itemIds) {
}
