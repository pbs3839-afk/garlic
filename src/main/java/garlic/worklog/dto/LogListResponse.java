package garlic.worklog.dto;

import java.util.List;

public record LogListResponse(int total, int offset, int limit, List<LogDto> items) {
}
