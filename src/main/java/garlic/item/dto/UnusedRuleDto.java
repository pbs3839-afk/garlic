package garlic.item.dto;

/** 검사가 지키지 않는 글 규칙 가운데 오래 지적도 인용도 없는 것. 팀 지식 화면이 "지울까요?"라고 묻는다. lastUsedAt이 null이면 한 번도 인용되지 않았다. */
public record UnusedRuleDto(long id, String title, long approvedAt, Long lastUsedAt) {
}
