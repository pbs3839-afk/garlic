package garlic.task.service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

import garlic.task.dto.TaskStaleDto;
import garlic.task.repository.TaskRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 맡은 뒤 신호(작업 기록, 작업 중 표시)가 HOURS 동안 없는 일을 풀어 다시 "열림"으로 돌린다. 세션이 사라져도 다른 사람이
 * 그 일을 가져갈 수 있게 한다. 푼 사람은 BY로 남고, 이력에는 release로 남는다. PR을 적은 일은 풀지 않는다.
 */
@Component
@EnableScheduling
public class StaleTakes {

	public static final String BY = "만료";

	public static final int HOURS = 24;

	private static final long HOUR = 3_600_000L;

	private static final Logger log = LoggerFactory.getLogger(StaleTakes.class);

	private final TaskRepository tasks;

	private final Clock clock;

	public StaleTakes(TaskRepository tasks, Clock clock) {
		this.tasks = tasks;
		this.clock = clock;
	}

	/** 15분마다(기본값) 돈다. 실패하면 로그만 남기고 다음 차례에 다시 한다. */
	@Scheduled(fixedDelayString = "${garlic.stale-takes.delay:PT15M}",
			initialDelayString = "${garlic.stale-takes.initial-delay:PT10M}")
	public void tick() {
		try {
			List<TaskStaleDto> released = release();
			if (!released.isEmpty()) {
				log.info("신호가 {}시간 없는 맡은 일 {}건을 풀었다: {}", HOURS, released.size(), released);
			}
		}
		catch (RuntimeException e) {
			log.warn("신호가 끊긴 맡은 일을 풀지 못했다. 다음 차례에 다시 한다: {}", e.getMessage());
		}
	}

	/** 푼 일을 돌려준다. 고른 뒤 사람이 바꾼 일은 updated_at이 달라 풀지 않는다. */
	public List<TaskStaleDto> release() {
		long now = this.clock.millis();
		List<TaskStaleDto> released = new ArrayList<>();
		for (TaskStaleDto stale : this.tasks.staleTaken(now - HOURS * HOUR)) {
			if (this.tasks.release(stale.project(), stale.taskId(), BY, stale.updatedAt(), now) == 1) {
				released.add(stale);
			}
		}
		return released;
	}

}
