package garlic.login.dto;

public record LoginRefusalDto(String code, String message, long expiresAt) {
}
