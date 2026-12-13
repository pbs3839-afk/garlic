package garlic.skillsuggest.dto;

/** recommend_setting의 결과. */
public record Recommended(long itemId, String kind, String url) {
}
