package garlic.member.dto;

/** 토큰의 주인. lastUsedAt은 토큰을 마지막으로 쓴 때이고, 쓴 적이 없으면 null이다. */
public record TokenHolderDto(long id, String name, Long lastUsedAt) {
}
