package garlic.project.dto;

/** suggestSkills: 이 파트의 에이전트가 GitHub 스킬 추천(find_skills, recommend_setting)을 쓰는지. */
public record RoleDto(String key, String label, boolean forAll, boolean active, boolean suggestSkills) {
}
