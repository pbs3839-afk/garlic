package garlic.news.dto;

public record NewsItemChangeDto(long id, long itemId, String change, String changedBy, long changedAt, String title,
		String author) {
}
