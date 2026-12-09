package garlic.item.dto;

import java.util.List;

import garlic.skillsuggest.dto.RecommendationView;

/** recommendation은 recommend_setting으로 올라온 AI 세팅이면 그 출처와 근거, 아니면 null이다. */
public record ReviewItemResponse(long id, String kind, String title, String summary, String body, String reason,
		List<String> roles, String author, String via, long createdAt, long updatedAt, ReviewReplacesResponse replaces,
		boolean setting, RecommendationView recommendation) {
}
