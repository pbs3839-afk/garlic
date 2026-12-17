package garlic.auth;

import java.time.Clock;
import java.util.HashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 에이전트 토큰 하나가 보내는 요청 수를 센다. 부하 시험(docs/load-test.md)에서 한 팀이 서버 CPU를 다 쓰면 다른 팀도 같이
 * 느려지는 것이 보여서 둔다.
 *
 * <p>{@code garlic.limits.requests-per-minute}(기본 300)는 토큰 하나가 1분에 보낼 수 있는 요청 수다. 0이면 끈다. 양동이
 * 방식이라 한꺼번에 그 수만큼 보낼 수 있고, 그 뒤로는 1분에 그 수만큼(기본은 초당 5번) 다시 찬다. 하루 한도
 * ({@code garlic.limits.*-per-day})는 만든 표시와 기록의 수를 세고, 이 한도는 읽기까지 모든 요청을 센다.
 *
 * <p>개인 토큰과 로그인 토큰을 따로 센다. 수는 메모리에 둔다. 서버를 다시 띄우면 지워진다. 서버가 한 대라는 것이 전제다.
 */
@Component
public class RequestLimit {

	/** 기억해 두는 토큰의 수. 넘치면 다 찬 양동이를 지우고, 그래도 넘치면 새 토큰은 세지 않는다. */
	static final int MAX_TOKENS = 50_000;

	private static final long MINUTE = 60_000L;

	private static final class Bucket {

		double left;

		long at;

	}

	private final Clock clock;

	private final int perMinute;

	private final Map<String, Bucket> byToken = new HashMap<>();

	public RequestLimit(Clock clock, @Value("${garlic.limits.requests-per-minute:300}") int perMinute) {
		this.clock = clock;
		this.perMinute = perMinute;
	}

	public int perMinute() {
		return this.perMinute;
	}

	/**
	 * 요청 하나를 센다. 받으면 0, 한도를 넘었으면 다시 보낼 수 있을 때까지 남은 초(1 이상)를 준다.
	 *
	 * @param token 토큰을 가리키는 값. 개인 토큰은 "member:번호", 로그인 토큰은 "login:번호"처럼 둘이 겹치지 않게 준다.
	 */
	public synchronized long take(String token) {
		if (this.perMinute <= 0) {
			return 0;
		}
		long now = this.clock.millis();
		Bucket bucket = this.byToken.get(token);
		if (bucket == null) {
			if (this.byToken.size() >= MAX_TOKENS) {
				this.byToken.values().removeIf(old -> fill(old, now) >= this.perMinute);
			}
			if (this.byToken.size() >= MAX_TOKENS) {
				return 0;
			}
			bucket = new Bucket();
			bucket.left = this.perMinute;
			bucket.at = now;
			this.byToken.put(token, bucket);
		}
		bucket.left = fill(bucket, now);
		bucket.at = now;
		if (bucket.left >= 1) {
			bucket.left -= 1;
			return 0;
		}
		double wait = (1 - bucket.left) * MINUTE / this.perMinute;
		return Math.max(1, (long) Math.ceil(wait / 1000));
	}

	private double fill(Bucket bucket, long now) {
		double back = (double) Math.max(0, now - bucket.at) * this.perMinute / MINUTE;
		return Math.min(this.perMinute, bucket.left + back);
	}

}
