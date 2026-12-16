package garlic.task.entity;

import java.time.LocalDate;

import garlic.task.dto.TaskDto;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "tasks")
public class TaskEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, updatable = false)
	private String project;

	@Column(nullable = false, updatable = false)
	private String title;

	@Column(nullable = false, updatable = false)
	private String body;

	@Column(updatable = false)
	private String role;

	@Column(name = "start_on")
	private LocalDate startOn;

	@Column(name = "due_on")
	private LocalDate dueOn;

	@Column(nullable = false)
	private String status;

	private String assignee;

	@Column(name = "taken_at")
	private Long takenAt;

	@Column(name = "taken_tool")
	private String takenTool;

	@Column(name = "created_by", nullable = false, updatable = false)
	private String createdBy;

	@Column(name = "created_via", nullable = false, updatable = false)
	private String createdVia;

	@Column(name = "created_tool", updatable = false)
	private String createdTool;

	@Column(name = "created_at", nullable = false, updatable = false)
	private long createdAt;

	@Column(name = "updated_by", nullable = false)
	private String updatedBy;

	@Column(name = "updated_at", nullable = false)
	private long updatedAt;

	@Column(name = "closed_by")
	private String closedBy;

	@Column(name = "closed_at")
	private Long closedAt;

	protected TaskEntity() {
	}

	public TaskEntity(String project, String title, String body, String role, LocalDate startOn, LocalDate dueOn, String by, String via, String tool,
			long now) {
		this.project = project;
		this.title = title;
		this.body = (body != null) ? body : "";
		this.role = role;
		this.startOn = startOn;
		this.dueOn = dueOn;
		this.status = TaskStatus.OPEN;
		this.createdBy = by;
		this.createdVia = via;
		this.createdTool = tool;
		this.createdAt = now;
		this.updatedBy = by;
		this.updatedAt = now;
	}

	public long id() {
		return this.id;
	}

	public TaskDto toTask() {
		return new TaskDto(this.id, this.title, this.body, this.role, this.startOn, this.dueOn, this.status, this.assignee,
				this.takenAt, this.takenTool, this.createdBy, this.createdVia, this.createdTool, this.createdAt,
				this.updatedBy, this.updatedAt, this.closedBy, this.closedAt);
	}

}
