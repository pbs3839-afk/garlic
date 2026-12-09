package garlic.skillsuggest.dto;

import java.util.List;

/** find_skills의 결과. words는 GitHub로 보낸 검색어들이다(한 번에 하나, 다시 찾았으면 둘). */
public record FoundSkills(List<String> languages, List<List<String>> words, List<SkillCandidate> candidates) {
}
