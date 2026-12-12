package garlic.item.dto;

import java.util.List;

public record ItemDto(long id, String project, String title, String kind, String status, String summary, String body,
		String reason, String author, String via, String approvedBy, Long approvedAt, Long replaces, Long replacedBy,
		long createdAt, long updatedAt, List<String> roles, GuardDto guard) {
}
