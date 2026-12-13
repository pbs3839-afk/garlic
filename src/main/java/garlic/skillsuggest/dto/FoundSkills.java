package garlic.skillsuggest.dto;

import java.util.List;

/**
 * find_skills의 결과. byWords면 에이전트가 준 낱말로만 찾아 저장소 언어를 읽지 않았다. words는 GitHub로 보낸 검색어들이다(한 번에 하나, 다시
 * 찾았으면 둘). byFit이면 후보가 검색 서버가 준 프로젝트와 맞는 순서이고, 아니면 별 많은 순서다.
 */
public record FoundSkills(boolean byWords, List<String> languages, List<List<String>> words, List<SkillCandidate> candidates,
		boolean byFit) {

	public FoundSkills(boolean byWords, List<String> languages, List<List<String>> words, List<SkillCandidate> candidates) {
		this(byWords, languages, words, candidates, false);
	}

}
