package garlic.login.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "login_sessions")
public class LoginSessionEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "user_id", nullable = false, updatable = false)
	private long userId;

	@Column(name = "token_hash", nullable = false, updatable = false)
	private String tokenHash;

	@Column(name = "created_at", nullable = false, updatable = false)
	private long createdAt;

	@Column(name = "expires_at", nullable = false, updatable = false)
	private long expiresAt;

	@Column(name = "ended_at")
	private Long endedAt;

	protected LoginSessionEntity() {
	}

	public LoginSessionEntity(long userId, String tokenHash, long now, long expiresAt) {
		this.userId = userId;
		this.tokenHash = tokenHash;
		this.createdAt = now;
		this.expiresAt = expiresAt;
	}

	public long id() {
		return this.id;
	}

	public long userId() {
		return this.userId;
	}

	public boolean live(long now) {
		return this.endedAt == null && this.expiresAt > now;
	}

}
