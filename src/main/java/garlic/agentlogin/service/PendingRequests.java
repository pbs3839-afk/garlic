package garlic.agentlogin.service;

import java.time.Clock;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import garlic.agentlogin.dto.PendingRequestDto;

import org.springframework.stereotype.Component;

/** 사람의 동의를 기다리는 로그인 요청. 메모리에만 10분 둔다. */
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

	/** 요청을 담는다. 전체, 보낸 곳, 프로그램마다의 한도에 닿으면 false다. 여럿이 같이 쓰는 프로그램은 프로그램 한도를 세지 않는다. */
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

	/** 요청을 꺼내지 않고 본다. */
	public synchronized Optional<PendingRequestDto> peek(String id) {
		PendingRequestDto found = (id == null || id.length() > 100) ? null : this.requests.get(id);
		if (found == null || found.expiresAt() <= this.clock.millis()) {
			return Optional.empty();
		}
		return Optional.of(found);
	}

	/** 요청을 꺼내 없앤다. */
	public synchronized Optional<PendingRequestDto> take(String id) {
		Optional<PendingRequestDto> found = peek(id);
		found.ifPresent(r -> this.requests.remove(id));
		return found;
	}

	public static long life() {
		return LIFE;
	}

}
