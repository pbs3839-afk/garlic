package garlic.agentlogin.service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import garlic.agentlogin.dto.AgentClientDto;
import garlic.agentlogin.repository.AgentClientRepository;
import garlic.auth.Tokens;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** 에이전트 프로그램 등록(OAuth 동적 등록)과 등록 한도. */
@Service
public class AgentClientService {

	static final int MAX_CLIENTS = 10_000;

	/**
	 * 하루(CREATED_WINDOW) 안에 만든 등록 수의 상한. 서버 계정은 agent_clients를 지우지 못해서(R_app_grants.sql) 쓰지 않는
	 * 등록이 쌓인다. 자리 수(MAX_CLIENTS)는 쓰지 않는 등록을 세지 않으므로, 이 상한이 없으면 등록만 되풀이해 표를 끝없이 키울 수
	 * 있다. 등록은 누구나 할 수 있어 누군가 이 상한을 채울 수 있다. 그래서 세는 기간을 하루로 두어, 채워도 새 등록이 막히는 것은
	 * 하루를 넘지 않고 표는 하루에 이만큼까지만 자란다.
	 */
	static final int MAX_CREATED = 5 * MAX_CLIENTS;

	static final long CREATED_WINDOW = 24 * 3600_000L;

	/** 보낸 곳마다 등록 수를 셀 때 IPv6을 묶는 앞자리 길이. */
	public static final int SOURCE_PREFIX_BITS = 48;

	private static final long HOUR = 3600_000L;

	private static final int NAME_MAX = 100;

	private final AgentClientRepository clients;

	private final int perSourcePerHour;

	private final int sharedPerHour;

	private final Map<String, Deque<Long>> recent = new HashMap<>();

	public AgentClientService(AgentClientRepository clients,
			@Value("${garlic.agent-login.register-per-hour:10}") int perSourcePerHour,
			@Value("${garlic.agent-login.shared-register-per-hour:300}") int sharedPerHour) {
		this.clients = clients;
		this.perSourcePerHour = perSourcePerHour;
		this.sharedPerHour = sharedPerHour;
	}

	/** 여럿이 같이 쓰는 주소 범위를 보낸 곳으로 적는 이름. 이 이름이면 더 큰 한도를 쓴다. */
	public static String sharedSource(String range) {
		return "shared:" + range;
	}

	public Optional<AgentClientDto> find(String clientId) {
		return this.clients.find(clientId);
	}

	/** 등록된 프로그램을 찾는다. 30일 넘게 쓰지 않은 등록은 없는 것으로 본다. */
	public Optional<AgentClientDto> known(String clientId, long now) {
		if (clientId == null || clientId.length() > 255 || CimdClients.isCimd(clientId)) {
			return Optional.empty();
		}
		return find(storedId(clientId)).filter(c -> c.lastUsedAt() > now - OAuthRules.CLIENT_IDLE);
	}

	/** DB에 적는 프로그램 번호. client_id가 주소면 그 해시로 바꾼다. */
	public static String storedId(String clientId) {
		return CimdClients.isUrl(clientId) ? CimdClients.internalId(clientId) : clientId;
	}

	public void touch(String clientId, long now) {
		this.clients.touch(clientId, now);
	}

	/** 보낸 곳이 한 시간 등록 한도를 넘었는지 본다. 부를 때마다 한 번으로 센다. */
	public boolean overSourceLimit(String source, long now) {
		int limit = source.startsWith("shared:") ? this.sharedPerHour : this.perSourcePerHour;
		return !allow(source, now, limit) || this.clients.countFrom(source, now - HOUR) >= limit;
	}

	/**
	 * 새 등록을 받을 자리가 없는지 본다. 자리를 셀 때 한 시간 넘게 토큰을 한 번도 받지 않은 등록은 세지 않는다. 다만 하루 안에
	 * 만든 등록이 MAX_CREATED에 닿으면 쓰는지와 상관없이 받지 않는다.
	 */
	public boolean full(long now) {
		return this.clients.countInUse(now - OAuthRules.CLIENT_IDLE, now - HOUR) >= MAX_CLIENTS
				|| this.clients.countCreated(now - CREATED_WINDOW) >= MAX_CREATED;
	}

	/** 프로그램을 등록하고 새 client_id를 준다. 한도는 부르는 쪽이 먼저 본다. */
	public String register(String name, List<String> redirects, String source, long now) {
		String clientId = Tokens.random();
		this.clients.insert(clientId, name, redirects, source, now);
		return clientId;
	}

	/**
	 * 등록 요청의 redirect_uris를 확인한다.
	 *
	 * @return 겹친 것을 뺀 주소 목록
	 * @throws OAuthError 1~5개가 아니거나 받지 않는 주소가 있을 때
	 */
	public static List<String> redirects(Object value) {
		if (!(value instanceof List<?> list) || list.isEmpty() || list.size() > 5) {
			throw OAuthError.invalidRedirectUri("redirect_uris는 1개에서 5개까지의 주소 목록으로 보내 주세요.");
		}
		List<String> out = new ArrayList<>();
		for (Object item : list) {
			if (!(item instanceof String uri) || !OAuthRules.allowedRedirect(uri)) {
				throw OAuthError.invalidRedirectUri(
						"돌아갈 주소는 이 컴퓨터의 http 주소나 Claude, Cursor 클라우드의 정해진 주소만 받아요. 예: http://localhost:53682/callback");
			}
			if (!out.contains(uri)) {
				out.add(uri);
			}
		}
		return out;
	}

	/**
	 * 등록 요청의 client_name을 다듬는다. 없으면 "이름 없는 프로그램"이다.
	 *
	 * @throws OAuthError 100자를 넘을 때
	 */
	public static String name(Object value) {
		String name = (value instanceof String text) ? OAuthRules.cleanName(text) : null;
		if (name == null) {
			return "이름 없는 프로그램";
		}
		if (name.length() > NAME_MAX) {
			throw OAuthError.invalidClientMetadata("client_name은 " + NAME_MAX + "자까지 쓸 수 있어요.");
		}
		return name;
	}

	/**
	 * grant_types와 response_types에 우리가 하는 것만 있는지 본다. 없으면 넘어간다.
	 *
	 * @throws OAuthError 다른 값이 있을 때
	 */
	public static void checkTypes(Map<String, Object> body) {
		checkSubset(body, "grant_types", List.of("authorization_code", "refresh_token"),
				"grant_types에는 authorization_code와 refresh_token만 쓸 수 있어요.");
		checkSubset(body, "response_types", List.of("code"), "response_types에는 code만 쓸 수 있어요.");
	}

	private static void checkSubset(Map<String, Object> body, String key, List<String> allowed, String message) {
		Object value = body.get(key);
		if (value == null) {
			return;
		}
		if (!(value instanceof List<?> list) || !allowed.containsAll(list)) {
			throw OAuthError.invalidClientMetadata(message);
		}
	}

	private synchronized boolean allow(String source, long now, int limit) {
		this.recent.values().removeIf(times -> {
			while (!times.isEmpty() && times.peekFirst() <= now - HOUR) {
				times.pollFirst();
			}
			return times.isEmpty();
		});
		Deque<Long> times = this.recent.computeIfAbsent(source, s -> new ArrayDeque<>());
		if (times.size() >= limit) {
			return false;
		}
		times.addLast(now);
		return true;
	}

}
