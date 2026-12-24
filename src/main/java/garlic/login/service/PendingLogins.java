package garlic.login.service;

import java.time.Clock;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import garlic.login.dto.PendingLoginDto;

import org.springframework.stereotype.Component;

/** 구글에 보내고 아직 돌아오지 않은 로그인. 메모리에만 10분 둔다. */
@Component
public class PendingLogins {

	public static final long LIFE = 10 * 60 * 1000L;

	private static final int MAX = 10_000;

	private static final int PER_SOURCE = 20;

	private final Map<String, PendingLoginDto> pending = new LinkedHashMap<>();

	private final Clock clock;

	public PendingLogins(Clock clock) {
		this.clock = clock;
	}

	/**
	 * 시작한 로그인을 담는다.
	 *
	 * @return 전체나 보낸 곳마다의 한도에 닿아 담지 못했으면 false
	 */
	public synchronized boolean put(String source, String state, String browserHash, String nonce, String codeVerifier,
			String next, String redirectUri) {
		long now = this.clock.millis();
		for (Iterator<PendingLoginDto> it = this.pending.values().iterator(); it.hasNext();) {
			if (it.next().expiresAt() <= now) {
				it.remove();
			}
		}
		if (this.pending.size() >= MAX
				|| this.pending.values().stream().filter(p -> p.source().equals(source)).count() >= PER_SOURCE) {
			return false;
		}
		this.pending.put(state, new PendingLoginDto(source, browserHash, nonce, codeVerifier, next, redirectUri, now + LIFE));
		return true;
	}

	/** state로 찾아 꺼낸다. 한 번만 쓸 수 있고, 10분이 지났으면 빈 값이다. */
	public synchronized Optional<PendingLoginDto> take(String state) {
		if (state == null || state.length() > 100) {
			return Optional.empty();
		}
		PendingLoginDto found = this.pending.remove(state);
		if (found == null || found.expiresAt() <= this.clock.millis()) {
			return Optional.empty();
		}
		return Optional.of(found);
	}

}
