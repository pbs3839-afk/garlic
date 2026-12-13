package garlic.ops.service;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.AppenderBase;
import jakarta.annotation.PreDestroy;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;

/**
 * 서버 로그의 경고와 오류를 종류별로 센다. 운영 요약(AIOps 2단계)이 읽는다.
 *
 * <p>종류는 (수준, 로거 이름, 예외 이름)이다. 로그의 글은 남기지 않는다. 글에는 메일 주소, 주소(IP), 사용자가 보낸 값이 섞일 수 있어서다.
 * 로거 이름과 예외 이름은 코드에 있는 이름이라 사용자 값이 들어가지 않는다. 서버가 다시 뜨면 0부터 센다.
 */
@Component
public class OpsLogCounter {

	/** 종류가 이보다 많아지면 새 종류는 {@value #OTHER}로 센다. 이상한 예외가 쏟아져도 메모리가 늘지 않게 한다. */
	static final int MAX_KINDS = 200;

	static final String OTHER = "(그 밖)";

	private final Map<Kind, Count> counts = new ConcurrentHashMap<>();

	private final Clock clock;

	private final AppenderBase<ILoggingEvent> appender;

	public OpsLogCounter(Clock clock) {
		this.clock = clock;
		this.appender = new AppenderBase<>() {
			@Override
			protected void append(ILoggingEvent event) {
				count(event);
			}
		};
		if (LoggerFactory.getILoggerFactory() instanceof LoggerContext context) {
			this.appender.setContext(context);
			this.appender.setName("garlic-ops-counter");
			this.appender.start();
			context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).addAppender(this.appender);
		}
	}

	@PreDestroy
	void stop() {
		if (LoggerFactory.getILoggerFactory() instanceof LoggerContext context) {
			context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).detachAppender(this.appender);
		}
		this.appender.stop();
	}

	void count(ILoggingEvent event) {
		Level level = event.getLevel();
		if (!level.isGreaterOrEqual(Level.WARN)) {
			return;
		}
		Kind kind = new Kind(level.toString(), shortName(event.getLoggerName()), exception(event.getThrowableProxy()));
		if (!this.counts.containsKey(kind) && this.counts.size() >= MAX_KINDS) {
			kind = new Kind(level.toString(), OTHER, OTHER);
		}
		long now = this.clock.millis();
		this.counts.computeIfAbsent(kind, k -> new Count(now)).add(now);
	}

	/** 지금까지 센 것. 종류마다 누적 횟수와 처음, 마지막으로 나온 때. */
	public Map<Kind, Seen> snapshot() {
		Map<Kind, Seen> copy = new java.util.HashMap<>();
		this.counts.forEach((kind, count) -> copy.put(kind, count.seen()));
		return copy;
	}

	static String shortName(String logger) {
		if (logger == null || logger.isBlank()) {
			return "-";
		}
		int dot = logger.lastIndexOf('.');
		return (dot < 0) ? logger : logger.substring(dot + 1);
	}

	static String exception(IThrowableProxy proxy) {
		if (proxy == null) {
			return "-";
		}
		IThrowableProxy root = proxy;
		while (root.getCause() != null && root.getCause() != root) {
			root = root.getCause();
		}
		return shortName(root.getClassName());
	}

	public record Kind(String level, String logger, String exception) {
	}

	public record Seen(long count, long first, long last) {
	}

	private static final class Count {

		private final AtomicLong count = new AtomicLong();

		private final long first;

		private volatile long last;

		Count(long first) {
			this.first = first;
		}

		void add(long now) {
			this.count.incrementAndGet();
			this.last = now;
		}

		Seen seen() {
			return new Seen(this.count.get(), this.first, this.last);
		}

	}

}
