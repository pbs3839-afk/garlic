package garlic.item.dto;

/**
 * 규칙을 기계가 지키는 수단. kind는 lint, test, hook 가운데 하나이고 check는 그 검사가 있는 곳(파일 경로나 CI 잡 이름)이다.
 * 기계 검사가 없는 규칙(사람과 에이전트의 판단으로 지키는 글 규칙)은 이 값 대신 null이다.
 */
public record GuardDto(String kind, String check) {
}
