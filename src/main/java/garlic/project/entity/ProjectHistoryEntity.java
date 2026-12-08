package garlic.project.entity;

import garlic.project.dto.ProjectHistoryDto;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "project_history")
public class ProjectHistoryEntity {

	@Id
	private Long id;

	@Column(nullable = false)
	private String project;

	@Column(nullable = false)
	private String target;

	@Column(name = "`key`", nullable = false)
	private String code;

	@Column(name = "changed_by", nullable = false)
	private String changedBy;

	@Column(nullable = false)
	private String snapshot;

	@Column(name = "changed_at", nullable = false)
	private long changedAt;

	protected ProjectHistoryEntity() {
	}

	public ProjectHistoryDto toChange() {
		return new ProjectHistoryDto(this.id, this.target, this.code, this.changedBy, this.snapshot, this.changedAt);
	}

}
