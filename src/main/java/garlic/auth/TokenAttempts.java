package garlic.auth;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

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
 * <p>세는 것은 틀렸거나 폐기된 토큰뿐이다. 토큰이 없는 요청과 다른 프로젝트의 토큰은 세지 않는다. 맞는 토큰이 와도 횟수를
 * 지우지 않는다. 지우면 토큰 하나를 가진 사람이 사이사이에 맞는 요청을 끼워 넣어 계속 틀릴 수 있다.
 *
 * <p>"보낸 곳"은 주소다. 같은 공유기를 쓰는 사람들은 주소가 같아서 한 곳으로 센다. 한 명이 틀린 토큰으로 계속 부르면
 * 같은 공유기의 팀 전체가 막힌다. IPv6은 앞의 64비트가 같으면 한 곳으로 본다. 한 사람이 그 뒤의 주소를 마음대로 바꿀 수
 * 있기 때문이다.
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

	/** 막힌 시간도 세는 시간도 지나서 더 기억할 것이 없는지 본다. */
	private boolean finished(Count count, long now) {
		return count.blockedUntil <= now && now - count.windowStart >= this.windowMillis;
	}

	/** 주소를 세는 단위로 바꾼다. IPv4는 그대로, IPv6은 앞의 64비트다. 읽지 못하는 글자는 그대로 쓴다. */
	static String source(String address) {
		if (address == null || address.isEmpty()) {
			return "unknown";
		}
		int zone = address.indexOf('%');
		String literal = (zone < 0) ? address : address.substring(0, zone);
		if (literal.indexOf(':') < 0 || !literal.matches("[0-9A-Fa-f:.]{2,45}")) {
			return address;
		}
		try {
			// 숫자로만 적힌 주소라서 이름을 찾으러 나가지 않는다.
			InetAddress parsed = InetAddress.getByName(literal);
			if (!(parsed instanceof Inet6Address)) {
				return parsed.getHostAddress();
			}
			byte[] bytes = parsed.getAddress();
			StringBuilder prefix = new StringBuilder();
			for (int i = 0; i < 8; i += 2) {
				prefix.append(Integer.toHexString(((bytes[i] & 0xff) << 8) | (bytes[i + 1] & 0xff))).append(':');
			}
			return prefix.append(":/64").toString();
		}
		catch (UnknownHostException e) {
			return address;
		}
	}

}
