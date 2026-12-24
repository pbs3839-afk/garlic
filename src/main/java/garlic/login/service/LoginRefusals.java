package garlic.login.service;

import java.time.Clock;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import garlic.login.dto.LoginRefusalDto;

import org.springframework.stereotype.Component;

/** 로그인이 거절된 이유를 화면이 물어볼 때까지 메모리에 2분 둔다. */
@Component
public class LoginRefusals {

	public static final long LIFE = 2 * 60 * 1000L;

	private static final int MAX = 10_000;

	private final Map<String, LoginRefusalDto> refusals = new LinkedHashMap<>();

	private final Clock clock;

	public LoginRefusals(Clock clock) {
		this.clock = clock;
	}

	/** 브라우저마다 마지막 거절 하나를 담는다. 자리가 없으면 false다. */
	public synchronized boolean put(String browserHash, String code, String message) {
		long now = this.clock.millis();
		for (Iterator<LoginRefusalDto> it = this.refusals.values().iterator(); it.hasNext();) {
			if (it.next().expiresAt() <= now) {
				it.remove();
			}
		}
		if (this.refusals.size() >= MAX && !this.refusals.containsKey(browserHash)) {
			return false;
		}
		this.refusals.put(browserHash, new LoginRefusalDto(code, message, now + LIFE));
		return true;
	}

	/** 담아 둔 거절을 꺼낸다. 한 번 읽으면 없어진다. */
	public synchronized Optional<LoginRefusalDto> take(String browserHash) {
		LoginRefusalDto found = this.refusals.remove(browserHash);
		if (found == null || found.expiresAt() <= this.clock.millis()) {
			return Optional.empty();
		}
		return Optional.of(found);
	}

}
