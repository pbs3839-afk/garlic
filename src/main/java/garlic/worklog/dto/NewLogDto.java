package garlic.worklog.dto;

import java.util.List;

public record NewLogDto(String project, String author, String agentRole, String tool, String summary, String changed,
		String nextRole, String handoffNote, String branch, String pr, List<Long> itemIds, long now, Long taskId) {
}
