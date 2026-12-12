package garlic.task.service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import garlic.task.dto.TaskDeployLinkDto;
import garlic.task.repository.TaskRepository;

import org.springframework.stereotype.Component;

/**
 * GitHub 웹훅이 PR 머지를 알리면 그 PR이 적힌 맡은 일을 끝낸다. 웹훅을 켠 프로젝트만 해당한다.
 * 할 일 하나에 PR 하나를 잇는 것이 규칙이라, 담당자가 그 할 일에 마지막으로 적은 PR이 머지되면 끝낸다.
 * 앞서 적은 PR만 머지되면 끝내지 않는다(뒤에 PR이 더 남았다는 뜻이다). 끝낸 사람은 BY로 남는다.
 */
@Component
public class DoneOnMerge {

	public static final String BY = "머지";

	private final TaskRepository tasks;

	private final Clock clock;

	public DoneOnMerge(TaskRepository tasks, Clock clock) {
		this.tasks = tasks;
		this.clock = clock;
	}

	/** repo는 "주인/이름"이다. 기록에 적힌 다른 저장소의 PR 주소는 세지 않는다. 끝낸 할 일 번호를 돌려준다. */
	public List<Long> finish(String project, String repo, long merged) {
		Map<Long, Set<Long>> lastPrs = new LinkedHashMap<>();
		Map<Long, Long> readAt = new LinkedHashMap<>();
		for (TaskDeployLinkDto link : this.tasks.takenWithPrs(project)) {
			Set<Long> prs = PrNumbers.of(link.pr(), repo);
			if (!prs.isEmpty()) {
				lastPrs.put(link.taskId(), prs); // 기록 순서대로 오니 마지막 것이 남는다.
			}
			readAt.put(link.taskId(), link.updatedAt());
		}
		List<Long> done = new ArrayList<>();
		long now = this.clock.millis();
		lastPrs.forEach((taskId, prs) -> {
			if (prs.contains(merged) && this.tasks.closeByDeploy(project, taskId, BY, readAt.get(taskId), now) == 1) {
				done.add(taskId);
			}
		});
		return done;
	}

}
