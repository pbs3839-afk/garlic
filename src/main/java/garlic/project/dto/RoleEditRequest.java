package garlic.project.dto;

/** suggestSkills는 비우면 꺼짐이다. */
public record RoleEditRequest(String key, String label, Boolean forAll, Boolean active, Boolean suggestSkills) {
}
