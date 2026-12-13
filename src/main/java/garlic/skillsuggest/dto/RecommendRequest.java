package garlic.skillsuggest.dto;

import java.util.List;

/** recommend_setting의 입력. roles를 비우면 role 하나다. */
public record RecommendRequest(String role, String repo, String path, String title, String summary, String reason,
		List<String> roles) {
}
