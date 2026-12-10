package garlic.project.dto;

/** forAll, active, suggestSkills는 비우면 거절한다. 새 파트는 화면이 suggestSkills를 false로 보낸다. */
public record RoleEditRequest(String key, String label, Boolean forAll, Boolean active, Boolean suggestSkills) {
}
