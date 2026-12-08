package garlic.member.dto;

public record InviteDto(long id, String project, String projectLabel, String email, String role, String name,
		String status, Long createdByUser, String invitedBy, long createdAt, long expiresAt) {

	public boolean open(long now) {
		return "pending".equals(this.status) && this.expiresAt > now;
	}

}
