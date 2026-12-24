package garlic.ops.service;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.distribution.CountAtBucket;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * 한 시간마다 누적 값을 남겨, 운영 요약이 "지난 24시간"과 "그 전 24시간"을 뺄셈으로 만든다.
 *
 * <p>값은 서버의 메모리에만 있다. 서버가 다시 뜨면(배포 등) 비고, 다시 쌓인다. DB와 파일에는 남기지 않는다.
 */
@Service
public class OpsSnapshots {

	/** 이만큼 지난 것은 버린다. 그 전 24시간과 비교하려면 48시간이 필요하다. */
	static final Duration KEEP = Duration.ofHours(49);

	/** 느린 요청의 기준. 서버 지표의 응답 시간 버킷(management.metrics.distribution.slo)에 같은 값이 있어야 한다. */
	static final double SLOW_SECONDS = 3.0;

	private final MeterRegistry registry;

	private final OpsLogCounter logs;

	private final Clock clock;

	private final long startedAt;

	private final Deque<OpsSnapshot> kept = new ArrayDeque<>();

	public OpsSnapshots(MeterRegistry registry, OpsLogCounter logs, Clock clock) {
		this.registry = registry;
		this.logs = logs;
		this.clock = clock;
		this.startedAt = clock.millis();
		keep(new OpsSnapshot(this.startedAt, Map.of(), Map.of(), Map.of(), 0));
	}

	/** 서버가 뜬 시각(밀리초). */
	public long startedAt() {
		return this.startedAt;
	}

	/** 서버가 뜬 뒤 한 시간마다 지금 값을 남긴다. */
	@Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT1H")
	public void hourly() {
		keep(now());
	}

	/** 지금의 누적 값. */
	public OpsSnapshot now() {
		Map<OpsSnapshot.Request, Long> requests = new HashMap<>();
		Map<OpsSnapshot.Request, Long> slow = new HashMap<>();
		// 요청 지표에서 (방법, 주소, 응답 코드)마다 요청 수를 센다
		for (Timer timer : this.registry.find("http.server.requests").timers()) {
			OpsSnapshot.Request key = new OpsSnapshot.Request(tag(timer, "method"), tag(timer, "uri"), tag(timer, "status"));
			requests.merge(key, timer.count(), Long::sum);
			if (streaming(key)) {
				continue;
			}
			// 3초 버킷에 든 수가 3초 안에 끝난 요청이다. 나머지를 느린 요청으로 센다
			long fast = -1;
			for (CountAtBucket bucket : timer.takeSnapshot().histogramCounts()) {
				if (bucket.bucket(TimeUnit.SECONDS) == SLOW_SECONDS) {
					fast = (long) bucket.count();
				}
			}
			if (fast >= 0 && timer.count() > fast) {
				slow.merge(key, timer.count() - fast, Long::sum);
			}
		}
		// 로그 경고·오류 수와 DB 연결 대기 실패 수를 더한다
		Map<OpsLogCounter.Kind, Long> logCounts = new HashMap<>();
		this.logs.snapshot().forEach((kind, seen) -> logCounts.put(kind, seen.count()));
		long timeouts = 0;
		for (Counter counter : this.registry.find("hikaricp.connections.timeout").counters()) {
			timeouts += (long) counter.count();
		}
		return new OpsSnapshot(this.clock.millis(), requests, slow, logCounts, timeouts);
	}

	/** 남겨 둔 것, 오래된 것부터. */
	public synchronized List<OpsSnapshot> kept() {
		return List.copyOf(this.kept);
	}

	// 새 값을 뒤에 붙이고 KEEP보다 오래된 것을 앞에서 버린다. 하나는 늘 남긴다
	synchronized void keep(OpsSnapshot snapshot) {
		this.kept.addLast(snapshot);
		long oldest = snapshot.at() - KEEP.toMillis();
		while (this.kept.size() > 1 && this.kept.peekFirst().at() < oldest) {
			this.kept.removeFirst();
		}
	}

	/** MCP의 GET은 서버가 보낼 것을 기다리며 오래 열어 두는 연결이라 느린 요청으로 세지 않는다. */
	static boolean streaming(OpsSnapshot.Request key) {
		return "GET".equals(key.method()) && key.uri().endsWith("/mcp");
	}

	private static String tag(Timer timer, String name) {
		String value = timer.getId().getTag(name);
		return (value == null) ? "-" : value;
	}

}
