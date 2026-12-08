package garlic.project.dto;

import java.util.List;

public record WaitingResponse(int count, Long oldestCreatedAt, List<WaitingItemResponse> items) {
}
