package garlic.ops.service;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

import garlic.health.service.HealthCheck;
import garlic.ops.dto.OpsSummary;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 운영 요약을 만든다. 지난 24시간과 그 전 24시간을, 한 시간마다 남긴 누적 값(OpsSnapshots)의 뺄셈으로 구한다.
 */
@Service
public class OpsSummaryService {

	// 한 구간의 길이
	static final Duration DAY = Duration.ofHours(24);

	// 바쁜 주소, 5xx, 느린 주소를 몇 개까지 보여 줄지
	static final int TOP = 5;

	// 로그 종류를 몇 개까지 보여 줄지
	static final int TOP_LOGS = 20;

	private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

	private static final DateTimeFormatter TIME = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

	private final OpsSnapshots snapshots;

	private final OpsLogCounter logs;

	private final HealthCheck health;

	private final MeterRegistry registry;

	private final Clock clock;

	private final String releaseFile;

	public OpsSummaryService(OpsSnapshots snapshots, OpsLogCounter logs, HealthCheck health, MeterRegistry registry, Clock clock,
			@Value("${garlic.release-file:}") String releaseFile) {
		this.snapshots = snapshots;
		this.logs = logs;
		this.health = health;
		this.registry = registry;
		this.clock = clock;
		this.releaseFile = releaseFile;
	}

	/**
	 * GET /p/{project}/ops/summary가 돌려줄 운영 요약. 서버 상태, 지난 24시간, 그 전 24시간, 값이 모자란 까닭을 담는다.
	 *
	 * @return 운영 요약. 서버가 뜬 지 24시간이 안 됐으면 last_24h는 뜬 때부터이고 previous_24h는 null이다
	 */
	public OpsSummary summary() {
		// 지금의 누적 값과 한 시간마다 남긴 값을 읽는다
		OpsSnapshot now = this.snapshots.now();
		List<OpsSnapshot> kept = this.snapshots.kept();
		Map<OpsLogCounter.Kind, OpsLogCounter.Seen> seen = this.logs.snapshot();
		List<String> notes = new ArrayList<>();

		// 24시간 전의 값을 찾는다. 없으면 서버가 뜬 때의 값으로 대신하고 그렇다고 적는다
		OpsSnapshot base = before(kept, now.at() - DAY.toMillis());
		boolean full = base != null;
		if (base == null) {
			base = kept.get(0);
			notes.add("서버가 " + hours(now.at() - this.snapshots.startedAt()) + "시간 전에 떠서 last_24h는 그때부터의 값이다. "
					+ "다시 뜨기 전의 값은 서버 메모리에만 있어서 사라졌다.");
		}
		OpsSummary.Window last = window(base, now, seen);

		// 24시간 전 값이 있을 때만 그 전 24시간을 만든다. 48시간 전 값도 있어야 한다
		OpsSummary.Window previous = null;
		if (full) {
			OpsSnapshot older = before(kept, base.at() - DAY.toMillis());
			if (older != null) {
				previous = window(older, base, null);
			}
		}
		if (previous == null) {
			notes.add("previous_24h가 없다. 서버가 48시간 넘게 떠 있어야 그 전 24시간과 비교할 수 있다.");
		}
		return new OpsSummary(time(now.at()), server(now.at()), last, previous, notes);
	}

	/** at 이전에 남긴 것 가운데 가장 늦은 것. 없으면 null. */
	static OpsSnapshot before(List<OpsSnapshot> kept, long at) {
		OpsSnapshot found = null;
		for (OpsSnapshot snapshot : kept) {
			if (snapshot.at() <= at) {
				found = snapshot;
			}
		}
		return found;
	}

	/**
	 * 두 시점의 누적 값을 빼서 그 사이의 요청 수, 4xx·5xx, 느린 요청, DB 연결 대기 실패, 로그 수를 만든다.
	 *
	 * @param seen 로그 종류마다 마지막으로 본 시각. 그 전 24시간에는 넘기지 않는다(null)
	 */
	static OpsSummary.Window window(OpsSnapshot from, OpsSnapshot to,
			Map<OpsLogCounter.Kind, OpsLogCounter.Seen> seen) {
		Map<OpsSnapshot.Request, Long> requests = minus(to.requests(), from.requests());
		Map<OpsSnapshot.Request, Long> slow = minus(to.slow(), from.slow());
		Map<OpsLogCounter.Kind, Long> logs = minus(to.logs(), from.logs());

		// 요청을 모두 세고, 4xx와 5xx를 따로 센다. 5xx는 주소마다 남긴다
		long total = 0;
		long client = 0;
		long server = 0;
		Map<String, Long> byRoute = new HashMap<>();
		List<OpsSummary.RouteCount> errors = new ArrayList<>();
		for (Map.Entry<OpsSnapshot.Request, Long> entry : requests.entrySet()) {
			OpsSnapshot.Request key = entry.getKey();
			long count = entry.getValue();
			total += count;
			if (key.status().startsWith("4")) {
				client += count;
			}
			if (key.status().startsWith("5")) {
				server += count;
				errors.add(new OpsSummary.RouteCount(route(key), key.status(), count));
			}
			byRoute.merge(route(key), count, Long::sum);
		}

		// 요청이 많은 주소부터 TOP개
		List<OpsSummary.RouteCount> busiest = byRoute.entrySet()
			.stream()
			.map(e -> new OpsSummary.RouteCount(e.getKey(), null, e.getValue()))
			.sorted(Comparator.comparingLong(OpsSummary.RouteCount::count).reversed().thenComparing(OpsSummary.RouteCount::route))
			.limit(TOP)
			.toList();

		// 3초 넘게 걸린 요청을 주소마다 센다
		List<OpsSummary.RouteCount> slowRoutes = new ArrayList<>();
		long slowTotal = 0;
		for (Map.Entry<OpsSnapshot.Request, Long> entry : slow.entrySet()) {
			slowTotal += entry.getValue();
			slowRoutes.add(new OpsSummary.RouteCount(route(entry.getKey()), entry.getKey().status(), entry.getValue()));
		}

		// 경고와 오류 로그를 수준마다 합치고, 종류마다 센다. 오류를 먼저, 많은 것부터 놓는다
		Map<String, Long> logTotals = new TreeMap<>();
		logTotals.put("ERROR", 0L);
		logTotals.put("WARN", 0L);
		List<OpsSummary.LogCount> logCounts = new ArrayList<>();
		for (Map.Entry<OpsLogCounter.Kind, Long> entry : logs.entrySet()) {
			OpsLogCounter.Kind kind = entry.getKey();
			logTotals.merge(kind.level(), entry.getValue(), Long::sum);
			OpsLogCounter.Seen last = (seen == null) ? null : seen.get(kind);
			logCounts.add(new OpsSummary.LogCount(kind.level(), kind.logger(), kind.exception(), entry.getValue(),
					(last == null) ? null : time(last.last())));
		}
		logCounts.sort(Comparator.comparing((OpsSummary.LogCount l) -> "ERROR".equals(l.level()) ? 0 : 1)
			.thenComparing(Comparator.comparingLong(OpsSummary.LogCount::count).reversed())
			.thenComparing(OpsSummary.LogCount::logger));

		return new OpsSummary.Window(time(from.at()), time(to.at()), hours(to.at() - from.at()), total, client, server,
				slowTotal, Math.max(0, to.poolTimeouts() - from.poolTimeouts()), busiest, top(errors, TOP),
				top(slowRoutes, TOP), logTotals, logCounts.subList(0, Math.min(TOP_LOGS, logCounts.size())));
	}

	// 지금 서버 상태: 뜬 시각, 배포된 판, DB 연결, 메모리(MB), DB 연결 수, 남은 디스크
	private OpsSummary.Server server(long now) {
		Runtime runtime = Runtime.getRuntime();
		long used = runtime.totalMemory() - runtime.freeMemory();
		File root = new File("/");
		long totalDisk = root.getTotalSpace();
		long freeDisk = root.getUsableSpace();
		return new OpsSummary.Server(time(this.snapshots.startedAt()), hours(now - this.snapshots.startedAt()), release(),
				this.health.up() ? "ok" : "down", used >> 20, runtime.maxMemory() >> 20, gauge("hikaricp.connections.active"),
				gauge("hikaricp.connections.pending"), round(freeDisk / 1e9),
				(totalDisk == 0) ? 0 : round(100.0 * (totalDisk - freeDisk) / totalDisk));
	}

	// 같은 이름의 지표를 모두 더한다. 값이 없으면(NaN) 뺀다
	private long gauge(String name) {
		double sum = 0;
		for (Gauge gauge : this.registry.find(name).gauges()) {
			double value = gauge.value();
			if (!Double.isNaN(value)) {
				sum += value;
			}
		}
		return (long) sum;
	}

	/** 배포된 판의 커밋 앞 7자. 파일이 없으면 null. */
	private String release() {
		if (this.releaseFile.isBlank()) {
			return null;
		}
		Path file = Path.of(this.releaseFile);
		if (!Files.isRegularFile(file)) {
			return null;
		}
		Properties properties = new Properties();
		try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			properties.load(reader);
		}
		catch (IOException e) {
			return null;
		}
		String commit = properties.getProperty("commit", "").trim();
		return commit.isEmpty() ? null : commit.substring(0, Math.min(7, commit.length()));
	}

	// later에서 earlier를 뺀다. 늘어난 키만 남긴다
	static <K> Map<K, Long> minus(Map<K, Long> later, Map<K, Long> earlier) {
		Map<K, Long> result = new HashMap<>();
		later.forEach((key, value) -> {
			long diff = value - earlier.getOrDefault(key, 0L);
			if (diff > 0) {
				result.put(key, diff);
			}
		});
		return result;
	}

	private static List<OpsSummary.RouteCount> top(List<OpsSummary.RouteCount> counts, int limit) {
		return counts.stream()
			.sorted(Comparator.comparingLong(OpsSummary.RouteCount::count).reversed().thenComparing(OpsSummary.RouteCount::route))
			.limit(limit)
			.toList();
	}

	private static String route(OpsSnapshot.Request key) {
		return key.method() + " " + key.uri();
	}

	// 서울 시각의 ISO 문자열
	static String time(long millis) {
		return TIME.format(Instant.ofEpochMilli(millis).atZone(SEOUL).withNano(0));
	}

	// 밀리초를 소수 한 자리의 시간으로
	static double hours(long millis) {
		return round(millis / 3_600_000.0);
	}

	private static double round(double value) {
		return Math.round(value * 10) / 10.0;
	}

}
