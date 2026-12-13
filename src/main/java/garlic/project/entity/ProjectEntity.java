package garlic.project.entity;

import garlic.project.dto.ProjectDto;
import garlic.project.dto.ProjectPathsDto;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "projects")
public class ProjectEntity {

	@Id
	@Column(name = "`key`", updatable = false)
	private String code;

	@Column(nullable = false)
	private String label;

	@Column(name = "created_at", nullable = false, updatable = false)
	private long createdAt;

	@Column(name = "space_id")
	private Long spaceId;

	@Column(name = "updated_by", nullable = false)
	private String updatedBy;

	@Column(name = "updated_at", nullable = false)
	private long updatedAt;

	@Column(name = "closed_by")
	private String closedBy;

	@Column(name = "closed_at")
	private Long closedAt;

	@Column(name = "repos")
	private String repos;

	@Column(name = "part_paths")
	private String partPaths;

	@Column(name = "github_webhook_secret")
	private String githubWebhookSecret;

	protected ProjectEntity() {
	}

	public ProjectDto toProject() {
		return new ProjectDto(this.code, this.label, this.spaceId, this.createdAt, this.closedAt);
	}

	public String label() {
		return this.label;
	}

	public long createdAt() {
		return this.createdAt;
	}

	public long updatedAt() {
		return this.updatedAt;
	}

	public String githubWebhookSecret() {
		return this.githubWebhookSecret;
	}

	public ProjectPathsDto toPaths() {
		return ProjectPathsDto.decode(this.repos, this.partPaths);
	}

}
