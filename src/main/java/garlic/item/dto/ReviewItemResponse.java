package garlic.item.dto;

import java.util.List;

public record ReviewItemResponse(long id, String kind, String title, String summary, String body, String reason,
		List<String> roles, String author, String via, long createdAt, long updatedAt, ReviewReplacesResponse replaces,
		boolean setting) {
}
