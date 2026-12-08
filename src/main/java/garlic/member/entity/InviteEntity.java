package garlic.member.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "invites")
public class InviteEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, updatable = false)
	private String project;

	@Column(nullable = false, updatable = false)
	private String email;

	@Column(nullable = false, updatable = false)
	private String role;

	@Column(updatable = false)
	private String name;

	@Column(name = "token_hash", nullable = false, updatable = false)
	private String tokenHash;

	@Column(nullable = false)
	private String status;

	@Column(name = "created_by_user", updatable = false)
	private Long createdByUser;

	@Column(name = "created_at", nullable = false, updatable = false)
	private long createdAt;

	@Column(name = "expires_at", nullable = false, updatable = false)
	private long expiresAt;

	@Column(name = "ended_at")
	private Long endedAt;

	@Column(name = "ended_by_user")
	private Long endedByUser;

	protected InviteEntity() {
	}

	public InviteEntity(String project, String email, String role, String name, String tokenHash, Long byUser, long now,
			long expiresAt) {
		this.project = project;
		this.email = email;
		this.role = role;
		this.name = name;
		this.tokenHash = tokenHash;
		this.status = "pending";
		this.createdByUser = byUser;
		this.createdAt = now;
		this.expiresAt = expiresAt;
	}

	public long id() {
		return this.id;
	}

}
