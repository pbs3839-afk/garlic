package garlic.worklog.dto;

import java.util.List;

/** slipIds는 itemIds 가운데 사람이나 리뷰가 어겼다고 지적한 규칙의 번호다. */
public record NewLogDto(String project, String author, String agentRole, String tool, String summary, String changed,
		String nextRole, String handoffNote, String branch, String pr, List<Long> itemIds, long now, Long taskId,
		List<Long> slipIds) {

	public NewLogDto(String project, String author, String agentRole, String tool, String summary, String changed,
			String nextRole, String handoffNote, String branch, String pr, List<Long> itemIds, long now, Long taskId) {
		this(project, author, agentRole, tool, summary, changed, nextRole, handoffNote, branch, pr, itemIds, now, taskId,
				List.of());
	}

}
