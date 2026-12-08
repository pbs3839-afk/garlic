package garlic.agentlogin.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import garlic.agentlogin.dto.HeldAgentLoginDto;

@Entity
@Table(name = "agent_logins")
public class AgentLoginEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, updatable = false)
	private String project;

	@Column(name = "user_id", nullable = false, updatable = false)
	private long userId;

	@Column(name = "client_id", nullable = false, updatable = false)
	private String clientId;

	@Column(nullable = false, updatable = false)
	private String scope;

	@Column(name = "access_hash", nullable = false)
	private String accessHash;

	@Column(name = "access_expires_at", nullable = false)
	private long accessExpiresAt;

	@Column(name = "refresh_hash", nullable = false)
	private String refreshHash;

	@Column(name = "refresh_expires_at", nullable = false)
	private long refreshExpiresAt;

	@Column(name = "prev_refresh_hash")
	private String prevRefreshHash;

	@Column(name = "rotated_at")
	private Long rotatedAt;

	@Column(name = "created_at", nullable = false, updatable = false)
	private long createdAt;

	@Column(name = "ends_at", nullable = false, updatable = false)
	private long endsAt;

	@Column(name = "last_used_at")
	private Long lastUsedAt;

	@Column(name = "revoked_at")
	private Long revokedAt;

	@Column(name = "revoked_by")
	private String revokedBy;

	@Column(name = "revoke_reason")
	private String revokeReason;

	protected AgentLoginEntity() {
	}

	public AgentLoginEntity(String project, long userId, String clientId, String scope, String accessHash, long accessExpiresAt,
			String refreshHash, long refreshExpiresAt, long now, long endsAt) {
		this.project = project;
		this.userId = userId;
		this.clientId = clientId;
		this.scope = scope;
		this.accessHash = accessHash;
		this.accessExpiresAt = accessExpiresAt;
		this.refreshHash = refreshHash;
		this.refreshExpiresAt = refreshExpiresAt;
		this.createdAt = now;
		this.endsAt = endsAt;
	}

	public long id() {
		return this.id;
	}

	public long rotatedAt() {
		return (this.rotatedAt != null) ? this.rotatedAt : 0L;
	}

	public HeldAgentLoginDto toHeld() {
		return new HeldAgentLoginDto(this.id, this.project, this.userId, this.clientId, this.scope, this.refreshExpiresAt,
				this.endsAt, this.revokedAt != null);
	}

}
