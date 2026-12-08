package garlic.task.dto;

import java.time.LocalDate;

import garlic.task.entity.TaskStatus;

public record TaskDto(long id, String title, String body, String role, LocalDate startOn, LocalDate dueOn, String status, String assignee,
		Long takenAt, String takenTool, String createdBy, String createdVia, String createdTool, long createdAt,
		String updatedBy, long updatedAt, String closedBy, Long closedAt) {

	public boolean closed() {
		return TaskStatus.DONE.equals(this.status) || TaskStatus.DROPPED.equals(this.status);
	}

}
