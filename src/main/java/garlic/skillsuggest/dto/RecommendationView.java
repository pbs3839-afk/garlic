package garlic.skillsuggest.dto;

/** 승인 화면에 보이는 추천 근거. url은 커밋에 고정한 파일 주소다. */
public record RecommendationView(String role, String tool, String repo, String path, String url, String commitSha,
		int stars, long pushedAt, String license) {
}
