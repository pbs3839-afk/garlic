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

/** 서버가 뜰 때 배포 파일에 적힌 PR 목록을 읽어, PR이 모두 배포된 맡은 할 일을 끝낸다. */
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

	/** 서버가 뜬 뒤 한 번 돈다. 배포 파일이 없거나 읽지 못해도 서버는 그대로 뜬다. */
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

	/**
	 * PR이 모두 배포된 맡은 할 일을 끝낸다.
	 *
	 * @param project 프로젝트 키
	 * @param repo 배포한 저장소(owner/name). 다른 저장소의 PR 주소는 세지 않는다
	 * @param deployed 배포에 들어간 PR 번호
	 * @param closed 머지하지 않고 닫은 PR 번호
	 * @return 끝낸 할 일 번호
	 */
	public List<Long> finish(String project, String repo, Set<Long> deployed, Set<Long> closed) {
		// 할 일마다 적힌 PR 번호를 모은다
		Map<Long, Set<Long>> prsByTask = new LinkedHashMap<>();
		Map<Long, Long> readAt = new LinkedHashMap<>();
		for (TaskDeployLinkDto link : this.tasks.takenWithPrs(project)) {
			prsByTask.computeIfAbsent(link.taskId(), id -> new TreeSet<>()).addAll(PrNumbers.of(link.pr(), repo));
			readAt.put(link.taskId(), link.updatedAt());
		}
		List<Long> done = new ArrayList<>();
		long now = this.clock.millis();
		prsByTask.forEach((taskId, prs) -> {
			// 머지 없이 닫은 PR은 빼고, 남은 PR이 모두 배포됐을 때만 끝낸다
			prs.removeIf(pr -> closed.contains(pr) && !deployed.contains(pr));
			if (!prs.isEmpty() && deployed.containsAll(prs)
					&& this.tasks.closeByDeploy(project, taskId, BY, readAt.get(taskId), now) == 1) {
				done.add(taskId);
			}
		});
		return done;
	}

}
