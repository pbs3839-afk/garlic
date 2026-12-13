package garlic.skillsuggest.dto;

/** find_skills가 주는 후보 하나. name과 description은 바깥 저장소의 글이라 다듬고 잘라서 준다. 없으면 빈 글이다. */
public record SkillCandidate(SkillSource source, RepoInfo repo, String name, String description) {
}
