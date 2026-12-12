package garlic.task.service;

import garlic.common.Rejection;
import garlic.task.dto.TaskDto;
import garlic.task.repository.TaskRepository;

import org.springframework.stereotype.Component;

@Component
public class MyTasks {

	private final TaskRepository tasks;

	public MyTasks(TaskRepository tasks) {
		this.tasks = tasks;
	}

	public TaskDto requireTaken(String project, String owner, long taskId) {
		TaskDto task = this.tasks.findForShare(project, taskId)
			.orElseThrow(() -> new Rejection("이 프로젝트에 없는 할 일 번호다(#" + taskId + ").",
					"brief의 \"내가 맡은 일\"에서 번호를 확인하거나 task_id를 비우고 다시 부른다."));
		if (task.closed()) {
			throw new Rejection("이미 끝났거나 취소한 할 일이다(#" + taskId + ").",
					"다시 할 일이면 사람에게 새 할 일을 만들어 달라고 하거나 task_id를 비우고 다시 부른다.");
		}
		if (task.assignee() == null && StaleTakes.BY.equals(task.updatedBy())) {
			throw new Rejection("맡은 뒤 " + StaleTakes.HOURS + "시간 동안 작업 기록도 작업 중 표시도 없어서 서버가 맡음을 풀었다(#" + taskId + ").",
					"이어서 하려면 take_task로 다시 가져온 뒤 다시 부른다. 할 일이 아니면 task_id를 비우고 다시 부른다.");
		}
		if (!owner.equals(task.assignee())) {
			String who = (task.assignee() == null) ? "아무도 맡지 않음" : "담당 " + task.assignee();
			throw new Rejection("내 주인(" + owner + ")이 맡은 할 일이 아니다(#" + taskId + ", " + who + ").",
					"사람이 화면의 할 일에서 가져가기를 누른 뒤 다시 부르거나, task_id를 비우고 다시 부른다.");
		}
		return task;
	}

}
