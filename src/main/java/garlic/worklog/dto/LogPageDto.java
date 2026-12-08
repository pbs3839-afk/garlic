package garlic.worklog.dto;

import java.util.List;

public record LogPageDto(int total, List<LogDto> items) {
}
