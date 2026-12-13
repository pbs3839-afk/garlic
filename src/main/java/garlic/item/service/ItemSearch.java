package garlic.item.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import garlic.item.dto.ItemLineDto;
import garlic.item.dto.ItemSearchDto;
import garlic.item.dto.ItemTextDto;
import garlic.item.repository.ItemRepository;
import garlic.search.SearchServer;
import garlic.search.SearchServer.Purpose;

import org.springframework.stereotype.Service;

/**
 * 항목 찾기(search_items)와 비슷한 유효 항목 찾기(add_item 뒤). 검색 서버가 켜져 있으면 한국어 형태소와 뜻으로 순서를 받고,
 * 꺼져 있거나 실패하거나 맞는 것이 없다고 하면 지금까지의 낱말 검색({@link ItemRepository#search},
 * {@link ItemRepository#similarValid})을 그대로 쓴다.
 */
@Service
public class ItemSearch {

	/** 검색 서버에 보내는 후보 수. 최근에 바뀐 것부터 고른다. */
	static final int CANDIDATES_MAX = 300;

	/** 후보 한 개에서 보내는 본문 길이. 제목과 요약은 늘 다 보낸다. */
	static final int BODY_SENT = 1_500;

	private final ItemRepository items;

	private final SearchServer server;

	public ItemSearch(ItemRepository items, SearchServer server) {
		this.items = items;
		this.server = server;
	}

	public ItemSearchDto search(String project, String query, String kind, String role, String status, int limit) {
		if (this.server.enabled()) {
			List<ItemTextDto> candidates = this.items.searchCandidates(project, kind, role, status, CANDIDATES_MAX);
			Optional<List<ItemLineDto>> ranked = ranked(Purpose.SEARCH, query, candidates, limit, true);
			if (ranked.isPresent() && !ranked.get().isEmpty()) {
				return new ItemSearchDto(ranked.get(), true, List.of(), true);
			}
		}
		return this.items.search(project, query, kind, role, status, limit);
	}

	public List<ItemLineDto> similarValid(String project, String kind, String title, String summary, long exceptId,
			int limit) {
		if (this.server.enabled()) {
			List<ItemTextDto> candidates = this.items.similarCandidates(project, kind, exceptId, CANDIDATES_MAX);
			Optional<List<ItemLineDto>> ranked = ranked(Purpose.SIMILAR, title + "\n" + summary, candidates, limit, false);
			if (ranked.isPresent() && !ranked.get().isEmpty()) {
				return ranked.get();
			}
		}
		return this.items.similarValid(project, kind, ItemRules.titleWords(title), exceptId, limit);
	}

	private Optional<List<ItemLineDto>> ranked(Purpose purpose, String query, List<ItemTextDto> candidates, int limit,
			boolean withBody) {
		Map<String, ItemLineDto> lines = new HashMap<>();
		List<SearchServer.Doc> docs = candidates.stream().map(item -> {
			ItemLineDto line = item.line();
			lines.put(Long.toString(line.id()), line);
			String text = line.title() + "\n" + line.summary();
			if (withBody && item.body() != null && !item.body().isBlank()) {
				String body = item.body();
				text += "\n" + ((body.codePointCount(0, body.length()) > BODY_SENT)
						? body.substring(0, body.offsetByCodePoints(0, BODY_SENT)) : body);
			}
			return new SearchServer.Doc(Long.toString(line.id()), text);
		}).toList();
		return this.server.rank(purpose, query, docs, limit).map(ids -> ids.stream().map(lines::get).limit(limit).toList());
	}

}
