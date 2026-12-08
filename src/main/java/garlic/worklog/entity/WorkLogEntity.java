package garlic.worklog.entity;

import java.util.List;

import garlic.worklog.dto.LogDto;
import garlic.worklog.dto.LogItemDto;
import garlic.worklog.dto.NewLogDto;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "work_logs")
public class WorkLogEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false)
	private String project;

	@Column(nullable = false)
	private String author;

	@Column(name = "agent_role", nullable = false)
	private String agentRole;

	private String tool;

	@Column(nullable = false)
	private String summary;

	@Column(nullable = false)
	private String changed;

	@Column(name = "next_role")
	private String nextRole;

	@Column(name = "handoff_note")
	private String handoffNote;

	private String branch;

	private String pr;

	@Column(name = "task_id")
	private Long taskId;

	@Column(name = "created_at", nullable = false)
	private long createdAt;

	protected WorkLogEntity() {
	}

	public WorkLogEntity(NewLogDto log) {
		this.project = log.project();
		this.author = log.author();
		this.agentRole = log.agentRole();
		this.tool = log.tool();
		this.summary = log.summary();
		this.changed = log.changed();
		this.nextRole = log.nextRole();
		this.handoffNote = log.handoffNote();
		this.branch = log.branch();
		this.pr = log.pr();
		this.taskId = log.taskId();
		this.createdAt = log.now();
	}

	public long id() {
		return this.id;
	}

	public LogDto toRow(List<LogItemDto> items) {
		return new LogDto(this.id, this.author, this.agentRole, this.tool, this.summary, this.changed,
				this.nextRole, this.handoffNote, this.branch, this.pr, this.createdAt, items);
	}

}
