package garlic.skillsuggest.dto;

import java.util.List;

/** find_skills의 결과. byWords면 에이전트가 준 낱말로만 찾아 저장소 언어를 읽지 않았다. words는 GitHub로 보낸 검색어들이다(한 번에 하나, 다시 찾았으면 둘). */
public record FoundSkills(boolean byWords, List<String> languages, List<List<String>> words, List<SkillCandidate> candidates) {
}
