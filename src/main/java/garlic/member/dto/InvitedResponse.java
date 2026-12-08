package garlic.member.dto;

public record InvitedResponse(PersonResponse person, String inviteUrl, long expiresAt) {
}
