package garlic.task.service;

import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import garlic.task.dto.TaskDeployLinkDto;
import garlic.task.repository.TaskRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class DoneOnDeploy implements ApplicationRunner {

	public static final String BY = "배포";

	private static final Logger log = LoggerFactory.getLogger(DoneOnDeploy.class);

	private final TaskRepository tasks;

	private final Clock clock;

	private final String releaseFile;

	public DoneOnDeploy(TaskRepository tasks, Clock clock, @Value("${garlic.release-file:}") String releaseFile) {
		this.tasks = tasks;
		this.clock = clock;
		this.releaseFile = releaseFile;
	}

	@Override
	public void run(ApplicationArguments args) {
		if (this.releaseFile.isBlank()) {
			return;
		}
		try {
			Optional<DeployedRelease> release = DeployedRelease.read(Path.of(this.releaseFile));
			if (release.isEmpty()) {
				log.info("배포 PR 목록이 없어서 할 일을 자동으로 끝내지 않는다: {}", this.releaseFile);
				return;
			}
			DeployedRelease r = release.get();
			List<Long> done = finish(r.project(), r.repo(), r.prs(), r.closed());
			log.info("배포 판 {}의 PR {}건으로 프로젝트 {}의 할 일 {}건을 끝냈다: {}", r.commit(), r.prs().size(), r.project(),
					done.size(), done);
		}
		catch (Exception e) {
			log.warn("배포 PR 목록으로 할 일을 끝내지 못했다. 서버는 그대로 뜬다: {}", e.getMessage());
		}
	}

	public List<Long> finish(String project, String repo, Set<Long> deployed, Set<Long> closed) {
		Map<Long, Set<Long>> prsByTask = new LinkedHashMap<>();
		Map<Long, Long> readAt = new LinkedHashMap<>();
		for (TaskDeployLinkDto link : this.tasks.takenWithPrs(project)) {
			prsByTask.computeIfAbsent(link.taskId(), id -> new TreeSet<>()).addAll(PrNumbers.of(link.pr(), repo));
			readAt.put(link.taskId(), link.updatedAt());
		}
		List<Long> done = new ArrayList<>();
		long now = this.clock.millis();
		prsByTask.forEach((taskId, prs) -> {
			prs.removeIf(pr -> closed.contains(pr) && !deployed.contains(pr));
			if (!prs.isEmpty() && deployed.containsAll(prs)
					&& this.tasks.closeByDeploy(project, taskId, BY, readAt.get(taskId), now) == 1) {
				done.add(taskId);
			}
		});
		return done;
	}

}
