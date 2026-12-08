package garlic.item.dto;

import java.util.List;

public record NewItemDto(String project, String title, String kind, String status, String summary, String body,
		String reason, String author, Long replaces, List<String> roles, long now) {
}
