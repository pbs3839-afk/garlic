package garlic.item.dto;

import java.util.List;

public record ItemRowDto(long id, String kind, String status, String title, String summary, List<String> roles,
		String author, String via, String approvedBy, long createdAt, long updatedAt, Long replaces, Long replacedBy, GuardDto guard) {
}
