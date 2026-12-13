package garlic.item.dto;

import java.util.List;

/**
 * search_items의 결과. byMeaning이면 검색 서버가 낱말 형태소와 뜻으로 맞는 것부터 세웠다. 아니면 지금까지처럼 낱말이 든 항목을
 * 최근에 바뀐 것부터 준다.
 */
public record ItemSearchDto(List<ItemLineDto> lines, boolean everyWord, List<String> unusedWords, boolean byMeaning) {

	public ItemSearchDto(List<ItemLineDto> lines, boolean everyWord, List<String> unusedWords) {
		this(lines, everyWord, unusedWords, false);
	}

}
