package garlic.member.entity;

import garlic.member.dto.AgentTokenDto;
import garlic.member.dto.TokenHolderDto;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "members")
public class MemberEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, updatable = false)
	private String project;

	@Column(nullable = false, updatable = false)
	private String name;

	@Column(nullable = false, updatable = false)
	private String kind;

	@Column(name = "token_hash", nullable = false, updatable = false)
	private String tokenHash;

	@Column(nullable = false)
	private String status;

	@Column(name = "created_by", nullable = false, updatable = false)
	private String createdBy;

	@Column(name = "created_at", nullable = false, updatable = false)
	private long createdAt;

	@Column(name = "revoked_by")
	private String revokedBy;

	@Column(name = "revoked_at")
	private Long revokedAt;

	@Column(name = "user_id")
	private Long userId;

	@Column(updatable = false)
	private String label;

	@Column(name = "last_used_at")
	private Long lastUsedAt;

	protected MemberEntity() {
	}

	public MemberEntity(String project, String name, String kind, String tokenHash, String by, long now, Long userId,
			String label) {
		this.project = project;
		this.name = name;
		this.kind = kind;
		this.tokenHash = tokenHash;
		this.status = "active";
		this.createdBy = by;
		this.createdAt = now;
		this.userId = userId;
		this.label = label;
	}

	public long id() {
		return this.id;
	}

	public TokenHolderDto toHolder() {
		return new TokenHolderDto(this.id, this.name, this.lastUsedAt);
	}

	public AgentTokenDto toAgentToken() {
		return new AgentTokenDto(this.id, this.userId, this.name, this.label, this.status, this.createdAt,
				this.lastUsedAt);
	}

}
