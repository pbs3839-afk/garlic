package garlic.item.dto;

import java.util.List;

import garlic.skillsuggest.dto.RecommendationView;

/** guard는 에이전트가 제안한 지키는 수단이다. 승인하면 그대로 믿는다. recommendation은 recommend_setting으로 올라온 AI 세팅이면 그 출처와 근거, 아니면 null이다. */
public record ReviewItemResponse(long id, String kind, String title, String summary, String body, String reason,
		List<String> roles, String author, String via, long createdAt, long updatedAt, ReviewReplacesResponse replaces,
		boolean setting, RecommendationView recommendation, GuardDto guard) {
}
