package garlic.item.dto;

/** 검색 서버에 보낼 항목 하나. 한 줄(번호, 종류, 상태, 제목, 요약)과 본문. 본문은 없을 수 있다(null). */
public record ItemTextDto(ItemLineDto line, String body) {
}
