package garlic.item.dto;

import java.util.List;

public record ItemSearchDto(List<ItemLineDto> lines, boolean everyWord, List<String> unusedWords) {
}
