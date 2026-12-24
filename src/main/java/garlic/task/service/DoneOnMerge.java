package garlic.task.service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import garlic.project.repository.ProjectRepository;
import garlic.task.dto.TaskDeployLinkDto;
import garlic.task.dto.TaskDto;
import garlic.task.entity.TaskStatus;
import garlic.task.repository.TaskRepository;

import org.springframework.stereotype.Component;

/**
 * GitHub 웹훅이 PR 머지를 알리면 그 PR이 적힌 맡은 일을 끝낸다. 웹훅을 켠 프로젝트만 해당한다.
 * 할 일 하나에 PR 하나를 잇는 것이 규칙이라, 담당자가 그 할 일에 마지막으로 적은 PR이 머지되면 끝낸다.
 * 앞서 적은 PR만 머지되면 끝내지 않는다(뒤에 PR이 더 남았다는 뜻이다). 끝낸 사람은 BY로 남는다.
 *
 * <p>머지된 뒤에 PR을 적는 일도 있어서, 서버가 뜬 뒤 알려 온 머지를 메모리에 최근 {@value #REMEMBERED}개까지 기억해 두고 PR을 적을
 * 때 다시 본다. 서버를 다시 띄우면 잊는다.
 */
@Component
public class DoneOnMerge {

	public static final String BY = "머지";

	static final int REMEMBERED = 1_000;

	private record Merged(String project, String repo, long number) {
	}

	private final Set<Merged> merges = new LinkedHashSet<>();

	private final TaskRepository tasks;

	private final ProjectRepository projects;

	private final Clock clock;

	public DoneOnMerge(TaskRepository tasks, ProjectRepository projects, Clock clock) {
		this.tasks = tasks;
		this.projects = projects;
		this.clock = clock;
	}

	/** repo는 "주인/이름"이다. 기록에 적힌 다른 저장소의 PR 주소는 세지 않는다. 끝낸 할 일 번호를 돌려준다. */
	public List<Long> finish(String project, String repo, long merged) {
		// DB를 읽기 전에 기억한다. 그 사이 커밋된 기록은 여기서든 finishIfMerged에서든 한쪽이 본다
		remember(new Merged(project, repo.toLowerCase(Locale.ROOT), merged));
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

	/**
	 * 맡은 일에 방금 적은 PR이 이미 머지된 것이면 그 일을 끝낸다. 기록이 커밋된 뒤에 부른다. 여러 PR을 적었으면 모두 머지됐을 때만
	 * 끝낸다. 저장소가 여럿인 프로젝트에서 번호만 적은 PR은 어느 저장소의 것인지 몰라 끝내지 않는다.
	 */
	public boolean finishIfMerged(String project, long taskId, String pr) {
		if (this.projects.paths(project).repos().size() > 1 && !PrNumbers.of(pr, "").isEmpty()) {
			return false;
		}
		boolean merged = mergesOf(project).entrySet().stream().anyMatch(repo -> {
			Set<Long> prs = PrNumbers.of(pr, repo.getKey());
			return !prs.isEmpty() && repo.getValue().containsAll(prs);
		});
		if (!merged) {
			return false;
		}
		TaskDto task = this.tasks.find(project, taskId).orElse(null);
		return task != null && TaskStatus.TAKEN.equals(task.status())
				&& this.tasks.closeByDeploy(project, taskId, BY, task.updatedAt(), this.clock.millis()) == 1;
	}

	private void remember(Merged merge) {
		synchronized (this.merges) {
			this.merges.add(merge);
			if (this.merges.size() > REMEMBERED) {
				this.merges.remove(this.merges.iterator().next());
			}
		}
	}

	/** 이 프로젝트에 알려 온 머지. 저장소마다 PR 번호를 모은다. */
	private Map<String, Set<Long>> mergesOf(String project) {
		Map<String, Set<Long>> byRepo = new LinkedHashMap<>();
		synchronized (this.merges) {
			for (Merged merge : this.merges) {
				if (merge.project().equals(project)) {
					byRepo.computeIfAbsent(merge.repo(), repo -> new TreeSet<>()).add(merge.number());
				}
			}
		}
		return byRepo;
	}

}
