package garlic.item.dto;

import java.util.List;

public record ItemListResponse(int total, int offset, int limit, List<ItemRowDto> items) {
}
