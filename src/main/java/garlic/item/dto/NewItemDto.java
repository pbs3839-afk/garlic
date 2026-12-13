package garlic.item.dto;

import java.util.List;

/** guard는 에이전트가 제안한 지키는 수단이다. 없으면 null. */
public record NewItemDto(String project, String title, String kind, String status, String summary, String body,
		String reason, String author, Long replaces, List<String> roles, long now, GuardDto guard) {

	public NewItemDto(String project, String title, String kind, String status, String summary, String body,
			String reason, String author, Long replaces, List<String> roles, long now) {
		this(project, title, kind, status, summary, body, reason, author, replaces, roles, now, null);
	}

}
