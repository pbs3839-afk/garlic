package garlic.worklog.dto;

import java.util.List;

public record LogDto(long id, String author, String agentRole, String tool, String summary, String changed,
		String nextRole, String handoffNote, String branch, String pr, long createdAt, List<LogItemDto> items) {
}
