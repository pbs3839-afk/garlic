package garlic.brief.dto;

/** 지켜야 할 것 가운데 사람이 지키는 수단을 정한 항목. kind는 lint, test, hook 가운데 하나다. */
public record BriefGuardDto(long id, String kind, String check) {
}
