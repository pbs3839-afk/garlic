package garlic.item.dto;

import java.util.List;

public record ItemDetailResponse(long id, String kind, String status, String title, String summary, String body,
		String reason, List<String> roles, String author, String via, String approvedBy, Long approvedAt,
		long createdAt, long updatedAt, ItemRefResponse replaces, ItemRefResponse replacedBy, List<ItemChangeDto> history,
		GuardDto guard) {
}
