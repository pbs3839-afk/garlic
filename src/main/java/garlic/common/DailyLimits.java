package garlic.common;

import java.time.Clock;
import java.util.function.LongUnaryOperator;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class DailyLimits {

	public static final long DAY = 86_400_000L;

	public enum Kind {

		SIGNUPS("새 가입", "이 서버"), PROJECTS("새 프로젝트", "내 계정"), ITEMS("항목", "이 프로젝트"), LOGS("작업 기록", "이 프로젝트"),
		TASKS("할 일", "이 프로젝트"), CLAIMS("작업 중 표시", "이 프로젝트");

		private final String what;

		private final String scope;

		Kind(String what, String scope) {
			this.what = what;
			this.scope = scope;
		}

	}

	private final Clock clock;

	private final int signups;

	private final int projects;

	private final int items;

	private final int logs;

	private final int tasks;

	private final int claims;

	public DailyLimits(Clock clock, @Value("${garlic.limits.signups-per-day:300}") int signups,
			@Value("${garlic.limits.projects-per-day:5}") int projects,
			@Value("${garlic.limits.items-per-day:300}") int items, @Value("${garlic.limits.logs-per-day:500}") int logs,
			@Value("${garlic.limits.tasks-per-day:300}") int tasks, @Value("${garlic.limits.claims-per-day:500}") int claims) {
		this.clock = clock;
		this.signups = signups;
		this.projects = projects;
		this.items = items;
		this.logs = logs;
		this.tasks = tasks;
		this.claims = claims;
	}

	public int limit(Kind kind) {
		return switch (kind) {
			case SIGNUPS -> this.signups;
			case PROJECTS -> this.projects;
			case ITEMS -> this.items;
			case LOGS -> this.logs;
			case TASKS -> this.tasks;
			case CLAIMS -> this.claims;
		};
	}

	public void forAgent(Kind kind, LongUnaryOperator countSince) {
		if (reached(kind, countSince)) {
			throw new Rejection(kind.scope + "에서 최근 24시간의 " + kind.what + " 수가 하루 한도(" + limit(kind) + "개)에 닿았다.",
					"같은 것을 되풀이해 부르고 있지 않은지 보고, 정말 필요하면 사람에게 알려 서버를 맡은 사람이 한도를 올리게 한다.");
		}
	}

	public void forPerson(Kind kind, LongUnaryOperator countSince) {
		if (reached(kind, countSince)) {
			throw new ApiError(HttpStatus.TOO_MANY_REQUESTS, "daily_limit", kind.scope + "에서 최근 24시간의 " + kind.what + " 수가 하루 한도("
					+ limit(kind) + "개)에 닿았어요. 내일 다시 해 주시고, 급하면 서버를 맡은 사람에게 말해 주세요.");
		}
	}

	private boolean reached(Kind kind, LongUnaryOperator countSince) {
		int limit = limit(kind);
		return limit > 0 && countSince.applyAsLong(this.clock.millis() - DAY) >= limit;
	}

}
