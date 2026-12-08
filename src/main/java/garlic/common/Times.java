package garlic.common;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * 시각을 글로 적는 방법. 도구들이 같은 방법으로 적는다.
 */
public final class Times {

	private static final long MINUTE = 60_000L;

	private static final long HOUR = 60 * MINUTE;

	private static final long DAY = 24 * HOUR;

	private Times() {
	}

	/** 얼마 전인지. 방금, 분, 시간, 일. */
	public static String ago(long now, long then) {
		long passed = Math.max(0, now - then);
		if (passed < MINUTE) {
			return "방금";
		}
		if (passed < HOUR) {
			return (passed / MINUTE) + "분 전";
		}
		if (passed < 2 * DAY) {
			return (passed / HOUR) + "시간 전";
		}
		return (passed / DAY) + "일 전";
	}

	/** 얼마 뒤인지. 분, 시간. 이미 지났으면 "지남"이다. */
	public static String until(long now, long then) {
		long left = then - now;
		if (left <= 0) {
			return "지남";
		}
		if (left < HOUR) {
			return Math.max(1, left / MINUTE) + "분 뒤";
		}
		return (left / HOUR) + "시간 " + ((left % HOUR) / MINUTE) + "분 뒤";
	}

	/** UTC 시각. 초까지. 예: 2026-11-16T09:00:00Z */
	public static String at(long millis) {
		return Instant.ofEpochMilli(millis).truncatedTo(ChronoUnit.SECONDS).toString();
	}

}
