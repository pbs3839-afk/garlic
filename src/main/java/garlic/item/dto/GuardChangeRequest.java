package garlic.item.dto;

/** 지켜야 할 것의 지키는 수단을 바꿀 때 보낸다. kind와 check를 둘 다 비우면 기계 검사가 없는 글 규칙으로 돌린다. */
public record GuardChangeRequest(String kind, String check, Long updatedAt) {
}
