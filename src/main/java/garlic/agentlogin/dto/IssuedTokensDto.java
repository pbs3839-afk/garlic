package garlic.agentlogin.dto;

public record IssuedTokensDto(String accessToken, String refreshToken, long expiresInSeconds, String scope) {
}
