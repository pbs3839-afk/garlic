package garlic.item.dto;

import java.util.List;

public record ItemPageDto(int total, List<ItemRowDto> items) {
}
