package garlic.project.dto;

import java.util.List;

public record OverviewResponse(WaitingResponse waiting, List<ActiveClaimResponse> claims, List<RecentLogResponse> recent,
		int agents, int computers, int connectedTokens, int people, int invited, List<DayResponse> activity, int myTasks) {
}
