package garlic.member.dto;

public record InviteViewResponse(String project, String projectLabel, String role, String invitedBy, String email,
		boolean forMe, long expiresAt) {
}
