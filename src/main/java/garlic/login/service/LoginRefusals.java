package garlic.login.service;

import java.time.Clock;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import garlic.login.dto.LoginRefusalDto;

import org.springframework.stereotype.Component;

@Component
public class LoginRefusals {

	public static final long LIFE = 2 * 60 * 1000L;

	private static final int MAX = 10_000;

	private final Map<String, LoginRefusalDto> refusals = new LinkedHashMap<>();

	private final Clock clock;

	public LoginRefusals(Clock clock) {
		this.clock = clock;
	}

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

	public synchronized Optional<LoginRefusalDto> take(String browserHash) {
		LoginRefusalDto found = this.refusals.remove(browserHash);
		if (found == null || found.expiresAt() <= this.clock.millis()) {
			return Optional.empty();
		}
		return Optional.of(found);
	}

}
