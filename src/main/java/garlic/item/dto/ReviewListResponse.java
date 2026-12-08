package garlic.item.dto;

import java.util.List;

public record ReviewListResponse(ReviewWaitingResponse waiting, List<ReviewItemResponse> items) {
}
