package garlic.auth;

import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 토큰을 틀린 횟수를 보낸 곳별로 센다. 정해 둔 횟수를 넘으면 그곳의 요청을 잠시 받지 않는다.
 *
 * <p>기준은 설정으로 바꾼다. 기본은 같은 곳에서 15분 안에 30번 틀리면 15분 동안 막는다.
 *
 * <ul>
 * <li>{@code garlic.auth.limit.max-failures}: 몇 번 틀리면 막을지. 0이면 제한을 끈다.</li>
 * <li>{@code garlic.auth.limit.window}: 그 횟수를 세는 시간. 첫 틀린 요청부터 잰다.</li>
 * <li>{@code garlic.auth.limit.block}: 막아 두는 시간.</li>
 * </ul>
 *
 * <p>세는 것은 이렇다.
 *
 * <ul>
 * <li>프로젝트 주소({@code /p/키/...})로 온 토큰 가운데 서버가 발급한 적 없는 것. 폐기됐거나 끝난 토큰처럼 서버가 아는
 * 값은 세지 않는다. 그 값을 가진 사람은 맞히려는 것이 아니라 예전 토큰을 그대로 쓰는 것이다.</li>
 * <li>모르는 세션 값, 실패한 구글 로그인, 모르는 초대 링크.</li>
 * <li>에이전트 로그인의 토큰 주소에서 모르는 프로그램과 받지 못한 코드나 갱신 토큰(invalid_grant).</li>
 * </ul>
 *
 * <p>다른 웹사이트가 방문자의 브라우저로 보내게 한 요청은 세지 않는다({@link #failed(HttpServletRequest)}). 세면 아무 웹사이트나
 * 방문자의 주소를 막을 수 있다.
 *
 * <p>토큰이 없는 요청과 다른 프로젝트의 토큰은 세지 않는다. 맞는 토큰이 와도 횟수를 지우지 않는다. 지우면 토큰 하나를
 * 가진 사람이 사이사이에 맞는 요청을 끼워 넣어 계속 틀릴 수 있다.
 *
 * <p>막힌 곳에서 온 요청이라도 살아 있는 로그인 세션을 가진 화면 요청은 받는다. 같은 공유기의 다른 사람이 틀린 값을
 * 보냈다고 이미 로그인한 사람까지 막지 않으려는 것이다.
 *
 * <p>"보낸 곳"은 주소다. 같은 공유기를 쓰는 사람들은 주소가 같아서 한 곳으로 센다. 한 명이 틀린 토큰으로 계속 부르면
 * 같은 공유기에서 아직 로그인하지 않은 사람과 에이전트가 막힌다. 주소를 묶는 방법은 {@link SourceKey} 에 있다.
 *
 * <p>횟수는 메모리에 둔다. 서버를 다시 띄우면 지워진다. 서버가 한 대라는 것이 전제다.
 */
@Component
public class TokenAttempts {

	/** 기억해 두는 곳의 수. 이보다 많아지면 끝난 것을 지우고, 그래도 넘치면 새로 온 곳은 세지 않는다. */
	static final int MAX_SOURCES = 10_000;

	private static final class Count {

		long windowStart;

		int failures;

		long blockedUntil;

	}

	private final Clock clock;

	private final int maxFailures;

	private final long windowMillis;

	private final long blockMillis;

	private final Map<String, Count> bySource = new HashMap<>();

	public TokenAttempts(Clock clock, @Value("${garlic.auth.limit.max-failures:30}") int maxFailures,
			@Value("${garlic.auth.limit.window:15m}") Duration window,
			@Value("${garlic.auth.limit.block:15m}") Duration block) {
		this.clock = clock;
		this.maxFailures = maxFailures;
		this.windowMillis = window.toMillis();
		this.blockMillis = block.toMillis();
	}

	/** 그곳이 막혀 있으면 풀릴 때까지 남은 초를 준다. 막혀 있지 않으면 0이다. */
	public synchronized long blockedSeconds(String address) {
		Count count = this.bySource.get(source(address));
		if (count == null) {
			return 0;
		}
		long left = count.blockedUntil - this.clock.millis();
		return (left <= 0) ? 0 : (left + 999) / 1000;
	}

	/** 틀린 토큰 하나를 센다. 이번 것으로 막히기 시작했으면 true다. */
	public synchronized boolean failed(String address) {
		if (this.maxFailures <= 0) {
			return false;
		}
		long now = this.clock.millis();
		String source = source(address);
		Count count = this.bySource.get(source);
		if (count == null) {
			if (this.bySource.size() >= MAX_SOURCES) {
				this.bySource.values().removeIf(old -> finished(old, now));
			}
			if (this.bySource.size() >= MAX_SOURCES) {
				return false;
			}
			count = new Count();
			count.windowStart = now;
			this.bySource.put(source, count);
		}
		if (count.blockedUntil > now) {
			return false;
		}
		if (now - count.windowStart >= this.windowMillis) {
			count.windowStart = now;
			count.failures = 0;
		}
		count.failures++;
		if (count.failures < this.maxFailures) {
			return false;
		}
		count.blockedUntil = now + this.blockMillis;
		count.windowStart = count.blockedUntil;
		count.failures = 0;
		return true;
	}

	/**
	 * 브라우저가 보낼 수 있는 요청의 틀린 값을 센다. 다른 웹사이트가 보내게 한 것이면 세지 않는다. 이 헤더는 브라우저가 붙이고
	 * 웹사이트가 바꾸지 못한다. 브라우저가 아닌 쪽은 지어낼 수 있지만, 여기로 오는 값은 모두 맞혀 볼 수 없는 무작위 값이다.
	 */
	public boolean failed(HttpServletRequest request) {
		String site = request.getHeader("Sec-Fetch-Site");
		if ("cross-site".equals(site) || "same-site".equals(site)) {
			return false;
		}
		return failed(request.getRemoteAddr());
	}

	/** 막힌 시간도 세는 시간도 지나서 더 기억할 것이 없는지 본다. */
	private boolean finished(Count count, long now) {
		return count.blockedUntil <= now && now - count.windowStart >= this.windowMillis;
	}

	/** 주소를 세는 단위로 바꾼다. 묶는 방법은 {@link SourceKey} 에 있다. */
	static String source(String address) {
		return SourceKey.of(address);
	}

}
