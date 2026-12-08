package garlic.member.dto;

public record PersonDto(long id, long userId, String name, String email, String role, long since) {
}
