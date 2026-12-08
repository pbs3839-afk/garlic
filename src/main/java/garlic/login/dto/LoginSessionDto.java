package garlic.login.dto;

public record LoginSessionDto(long id, long userId, String email, String name, boolean live) {
}
