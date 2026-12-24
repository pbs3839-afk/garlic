package garlic.skillsuggest.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import garlic.item.dto.ItemTextDto;
import garlic.item.dto.SettingItemDto;
import garlic.item.entity.ItemStatus;
import garlic.item.repository.ItemRepository;
import garlic.search.SearchServer;
import garlic.search.SearchServer.Purpose;
import garlic.skillsuggest.dto.SkillCandidate;

import org.springframework.stereotype.Service;

/**
 * find_skills 후보를 이 프로젝트와 얼마나 맞는지 순서로 다시 놓는다. 프로젝트 쪽 글(파트, 저장소 언어, 승인된 세팅, 최근 유효 항목)은
 * 팀 서버 안의 검색 서버로만 가고 GitHub로는 나가지 않는다. 검색 서버가 꺼져 있거나 실패하면 받은 순서(별 많은 순서)를 그대로 둔다.
 */
@Service
public class SkillFit {

	/** 프로젝트 글에 넣는 최근 유효 항목 수. */
	static final int ITEMS_USED = 20;

	/** 프로젝트 글에 넣는 승인된 세팅 수. */
	static final int SETTINGS_USED = 20;

	private final ItemRepository items;

	private final SearchServer server;

	public SkillFit(ItemRepository items, SearchServer server) {
		this.items = items;
		this.server = server;
	}

	/** 다시 놓은 후보. byFit이 false면 받은 순서 그대로다. */
	public record Ordered(List<SkillCandidate> candidates, boolean byFit) {
	}

	/**
	 * 후보를 이 프로젝트 글과 가까운 순서로 다시 놓는다.
	 *
	 * @param project 프로젝트 키
	 * @param role 파트 키
	 * @param terms 보낸 검색어
	 * @param languages 설정 저장소의 언어
	 * @param candidates 별 많은 순서로 받은 후보
	 * @return 다시 놓은 후보. 검색 서버가 꺼졌거나 실패하면 받은 순서 그대로
	 */
	public Ordered order(String project, String role, List<String> terms, List<String> languages,
			List<SkillCandidate> candidates) {
		if (!this.server.enabled() || candidates.size() < 2) {
			return new Ordered(candidates, false);
		}
		// 같은 출처는 하나로 합쳐 검색 서버에 보낼 글을 만든다
		Map<String, SkillCandidate> byId = new LinkedHashMap<>();
		List<SearchServer.Doc> docs = new ArrayList<>();
		for (SkillCandidate candidate : candidates) {
			String id = candidate.source().fullName() + "/" + candidate.source().path();
			if (byId.putIfAbsent(id, candidate) == null) {
				docs.add(new SearchServer.Doc(id, String.join("\n", candidate.source().fullName(),
						candidate.source().path(), candidate.name(), candidate.description())));
			}
		}
		Optional<List<String>> ranked = this.server.rank(Purpose.SKILLS, projectText(project, role, terms, languages),
				docs, docs.size());
		if (ranked.isEmpty() || ranked.get().isEmpty()) {
			return new Ordered(candidates, false);
		}
		// 검색 서버가 준 순서대로 놓고, 순위에 없는 것은 뒤에 붙인다
		List<SkillCandidate> ordered = new ArrayList<>();
		for (String id : ranked.get()) {
			SkillCandidate candidate = byId.remove(id);
			if (candidate != null) {
				ordered.add(candidate);
			}
		}
		ordered.addAll(byId.values());
		return new Ordered(List.copyOf(ordered), true);
	}

	/** 파트, 검색어, 언어, 승인된 세팅, 최근 유효 항목을 줄마다 모은 프로젝트 글. 팀 서버 밖으로 나가지 않는다. */
	private String projectText(String project, String role, List<String> terms, List<String> languages) {
		List<String> lines = new ArrayList<>();
		lines.add(role);
		lines.add(String.join(" ", terms));
		lines.add(String.join(" ", languages));
		List<SettingItemDto> settings = this.items.approvedSettings(project, role);
		for (SettingItemDto setting : settings.subList(0, Math.min(SETTINGS_USED, settings.size()))) {
			lines.add(setting.title() + " " + setting.summary());
		}
		for (ItemTextDto item : this.items.searchCandidates(project, null, role, ItemStatus.VALID, ITEMS_USED)) {
			lines.add(item.line().title() + " " + item.line().summary());
		}
		return String.join("\n", lines.stream().filter(line -> line != null && !line.isBlank()).toList());
	}

}
