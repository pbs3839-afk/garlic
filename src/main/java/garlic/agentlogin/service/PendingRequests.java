package garlic.agentlogin.service;

import java.time.Clock;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import garlic.agentlogin.dto.PendingRequestDto;

import org.springframework.stereotype.Component;

@Component
public class PendingRequests {

	static final long LIFE = 10 * 60 * 1000L;

	private static final int MAX = 10_000;

	private static final int PER_SOURCE = 20;

	private static final int PER_CLIENT = 20;

	private final Map<String, PendingRequestDto> requests = new LinkedHashMap<>();

	private final Clock clock;

	public PendingRequests(Clock clock) {
		this.clock = clock;
	}

	public synchronized boolean put(String id, PendingRequestDto request) {
		long now = this.clock.millis();
		for (Iterator<PendingRequestDto> it = this.requests.values().iterator(); it.hasNext();) {
			if (it.next().expiresAt() <= now) {
				it.remove();
			}
		}
		if (this.requests.size() >= MAX
				|| this.requests.values().stream().filter(r -> r.source().equals(request.source())).count() >= PER_SOURCE
				|| (!CimdClients.isCimd(request.clientId()) && !OAuthRules.hostedRedirect(request.redirectUri()) && this.requests.values()
					.stream()
					.filter(r -> r.clientId().equals(request.clientId()))
					.count() >= PER_CLIENT)) {
			return false;
		}
		this.requests.put(id, request);
		return true;
	}

	public synchronized Optional<PendingRequestDto> peek(String id) {
		PendingRequestDto found = (id == null || id.length() > 100) ? null : this.requests.get(id);
		if (found == null || found.expiresAt() <= this.clock.millis()) {
			return Optional.empty();
		}
		return Optional.of(found);
	}

	public synchronized Optional<PendingRequestDto> take(String id) {
		Optional<PendingRequestDto> found = peek(id);
		found.ifPresent(r -> this.requests.remove(id));
		return found;
	}

	public static long life() {
		return LIFE;
	}

}
