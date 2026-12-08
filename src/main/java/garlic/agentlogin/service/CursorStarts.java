package garlic.agentlogin.service;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

@Component
public class CursorStarts {

	static final long LIFE = 10 * 60 * 1000L;

	private static final int MAX = 10_000;

	private final Map<String, Long> starts = new LinkedHashMap<>();

	private final Clock clock;

	public CursorStarts(Clock clock) {
		this.clock = clock;
	}

	public synchronized long start(long userId, String project) {
		long now = this.clock.millis();
		this.starts.values().removeIf(startedAt -> startedAt + LIFE <= now);
		String key = key(userId, project);
		this.starts.remove(key);
		if (this.starts.size() >= MAX) {
			this.starts.remove(this.starts.keySet().iterator().next());
		}
		this.starts.put(key, now);
		return now + LIFE;
	}

	public synchronized boolean ready(long userId, String project, long requestedAt) {
		Long startedAt = this.starts.get(key(userId, project));
		return startedAt != null && startedAt <= requestedAt && startedAt + LIFE > this.clock.millis();
	}

	public synchronized boolean take(long userId, String project, long requestedAt) {
		boolean ready = ready(userId, project, requestedAt);
		if (ready) {
			this.starts.remove(key(userId, project));
		}
		return ready;
	}

	private static String key(long userId, String project) {
		return userId + "/" + project;
	}

}
