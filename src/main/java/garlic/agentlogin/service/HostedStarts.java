package garlic.agentlogin.service;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

/** 사람이 "연결 시작"을 누른 때를 메모리에 10분 둔다. 서버가 다시 뜨면 없어진다. */
@Component
public class HostedStarts {

	static final long LIFE = 10 * 60 * 1000L;

	private static final int MAX = 10_000;

	private final Map<String, Long> starts = new LinkedHashMap<>();

	private final Clock clock;

	public HostedStarts(Clock clock) {
		this.clock = clock;
	}

	/** 연결 시작을 적고 끝나는 시각을 준다. 자리가 차면 가장 오래된 것을 지운다. */
	public synchronized long start(long userId, String project, HostedService service) {
		long now = this.clock.millis();
		this.starts.values().removeIf(startedAt -> startedAt + LIFE <= now);
		String key = key(userId, project, service);
		this.starts.remove(key);
		if (this.starts.size() >= MAX) {
			this.starts.remove(this.starts.keySet().iterator().next());
		}
		this.starts.put(key, now);
		return now + LIFE;
	}

	/** 시작을 누른 뒤에 온 로그인 요청인지 본다. */
	public synchronized boolean ready(long userId, String project, HostedService service, long requestedAt) {
		Long startedAt = this.starts.get(key(userId, project, service));
		return startedAt != null && startedAt <= requestedAt && startedAt + LIFE > this.clock.millis();
	}

	/** {@link #ready}와 같이 보고, 맞으면 시작을 써 버린다. */
	public synchronized boolean take(long userId, String project, HostedService service, long requestedAt) {
		boolean ready = ready(userId, project, service, requestedAt);
		if (ready) {
			this.starts.remove(key(userId, project, service));
		}
		return ready;
	}

	private static String key(long userId, String project, HostedService service) {
		return userId + "/" + project + "/" + service.key();
	}

}
