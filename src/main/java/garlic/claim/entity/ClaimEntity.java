package garlic.claim.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "work_claims")
public class ClaimEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, updatable = false)
	private String project;

	@Column(nullable = false, updatable = false)
	private String author;

	@Column(name = "agent_role", nullable = false, updatable = false)
	private String agentRole;

	@Column(updatable = false)
	private String tool;

	@Column(nullable = false, updatable = false)
	private String branch;

	@Column(nullable = false, updatable = false)
	private String summary;

	@Column(name = "task_id")
	private Long taskId;

	@Column(nullable = false)
	private String status;

	@Column(name = "created_at", nullable = false, updatable = false)
	private long createdAt;

	@Column(name = "expires_at", nullable = false)
	private long expiresAt;

	protected ClaimEntity() {
	}

	public ClaimEntity(String project, String author, String role, String tool, String branch, String summary, Long taskId,
			long now, long expiresAt) {
		this.project = project;
		this.author = author;
		this.agentRole = role;
		this.tool = tool;
		this.branch = branch;
		this.summary = summary;
		this.taskId = taskId;
		this.status = "active";
		this.createdAt = now;
		this.expiresAt = expiresAt;
	}

	public long id() {
		return this.id;
	}

}
