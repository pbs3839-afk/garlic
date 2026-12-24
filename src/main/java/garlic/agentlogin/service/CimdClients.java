package garlic.agentlogin.service;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import garlic.agentlogin.dto.AgentClientDto;
import garlic.agentlogin.repository.AgentClientRepository;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** client_id가 주소인 프로그램(CIMD). 그 주소의 문서를 읽어 이름과 돌아갈 주소를 알아낸다. 읽은 결과는 메모리에 잠시 둔다. */
@Component
public class CimdClients {

	public static final String PREFIX = "cimd_";

	static final String SOURCE = "cimd";

	static final long GOOD_LIFE = 3600_000L;

	static final long BAD_LIFE = 60_000L;

	static final long STALE_LIFE = 24 * 3600_000L;

	static final int FETCH_PER_SOURCE = 20;

	static final int FETCH_PER_HOUR = 300;

	private static final long HOUR = 3600_000L;

	private static final int CACHE_MAX = 1000;

	private static final int URL_MAX = 255;

	private static final int REDIRECTS_MAX = 5;

	private static final Pattern HOST = Pattern.compile("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+");

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final Logger log = LoggerFactory.getLogger(CimdClients.class);

	public record Resolved(AgentClientDto client, String problem) {
	}

	record Document(String name, List<String> redirects) {
	}

	private record Cached(Document document, String problem, long until, boolean unread) {
	}

	private final CimdFetcher fetcher;

	private final AgentClientRepository clients;

	private final Map<String, Cached> cache = new LinkedHashMap<>(16, 0.75f, true);

	private final Map<String, Cached> good = new LinkedHashMap<>(16, 0.75f, true);

	private final Map<String, Deque<Long>> fetches = new HashMap<>();

	public CimdClients(CimdFetcher fetcher, AgentClientRepository clients) {
		this.fetcher = fetcher;
		this.clients = clients;
	}

	/** client_id가 https 주소인지. */
	public static boolean isUrl(String clientId) {
		return clientId != null && clientId.startsWith("https://");
	}

	/** DB 번호가 주소로 온 프로그램의 것인지. */
	public static boolean isCimd(String internalId) {
		return internalId != null && internalId.startsWith(PREFIX);
	}

	/** 주소를 해시로 바꾼 DB 번호. */
	public static String internalId(String url) {
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256").digest(url.getBytes(StandardCharsets.UTF_8));
			return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	/** 받는 모양의 주소인지 본다. 이름으로 된 호스트의 443 포트와 경로만 받고, 계정, 물음표 뒤, #, 점 경로는 받지 않는다. */
	static Optional<URI> checkUrl(String url) {
		if (!isUrl(url) || url.length() > URL_MAX) {
			return Optional.empty();
		}
		URI uri;
		try {
			uri = new URI(url);
		}
		catch (URISyntaxException e) {
			return Optional.empty();
		}
		String host = uri.getHost();
		String path = uri.getRawPath();
		boolean dotSegment = path != null && (("/" + path + "/").matches(".*/\\.{1,2}/.*") || path.toLowerCase().contains("%2e"));
		if (!"https".equals(uri.getScheme()) || host == null || !HOST.matcher(host).matches() || host.matches("[0-9.]+")
				|| uri.getRawUserInfo() != null || (uri.getPort() != -1 && uri.getPort() != 443) || uri.getRawQuery() != null
				|| uri.getRawFragment() != null || path == null || path.length() < 2 || dotSegment
				|| !url.equals("https://" + uri.getRawAuthority() + path)) {
			return Optional.empty();
		}
		return Optional.of(uri);
	}

	/**
	 * 주소의 문서로 프로그램을 알아낸다.
	 *
	 * @param url client_id로 온 주소
	 * @param source 보낸 곳. 문서를 읽는 횟수를 이것마다 센다
	 * @param now 지금 시각
	 * @return 프로그램, 또는 사람에게 보여 줄 이유
	 */
	public Resolved resolve(String url, String source, long now) {
		Optional<URI> uri = checkUrl(url);
		if (uri.isEmpty()) {
			return new Resolved(null, "client_id가 https 주소지만 정해진 모양이 아니에요. 에이전트를 만든 곳에 알려 주세요.");
		}
		// 담아 둔 것이 없으면 한도 안에서 문서를 읽는다
		Cached cached = cached(url, now);
		if (cached == null && allowFetch(source, now)) {
			cached = load(url, uri.get(), now);
			store(url, cached);
		}
		if (cached == null || cached.unread()) {
			// 읽지 못했으면 하루 안에 받은 멀쩡한 문서를 대신 쓴다
			Cached good = lastGood(url, now);
			if (good != null) {
				log.warn("프로그램 정보 문서를 새로 읽지 못해 전에 받은 것을 씀: 호스트={}", uri.get().getHost());
				cached = good;
			}
			else if (cached == null) {
				return new Resolved(null, "프로그램 정보 문서를 너무 자주 읽었어요. 한 시간 뒤에 다시 해 주세요.");
			}
		}
		if (cached.document() == null) {
			return new Resolved(null, cached.problem());
		}
		String id = internalId(url);
		Document document = cached.document();
		Optional<AgentClientDto> stored = this.clients.find(id);
		return new Resolved(new AgentClientDto(id, document.name(), document.redirects(),
				stored.map(AgentClientDto::createdAt).orElse(now), stored.map(AgentClientDto::lastUsedAt).orElse(now)), null);
	}

	/** 사람이 동의한 프로그램을 DB에 적는다. 이미 있으면 쓴 때만 새로 적는다. 그래야 30일 넘게 쓰지 않은 프로그램도 토큰을 받는다. */
	public void remember(String id, String name, String redirect, long now) {
		if (!isCimd(id)) {
			return;
		}
		if (this.clients.find(id).isPresent()) {
			this.clients.touch(id, now);
			return;
		}
		try {
			this.clients.insert(id, name, List.of(redirect), SOURCE, now);
		}
		catch (DataIntegrityViolationException e) {
			log.info("프로그램 정보 문서 등록이 겹쳐서 있던 것을 씀: 프로그램={}", id);
		}
	}

	private Cached load(String url, URI uri, long now) {
		String text;
		try {
			text = this.fetcher.fetch(uri);
		}
		catch (IOException e) {
			log.warn("프로그램 정보 문서를 읽지 못함: 호스트={} 이유={}", uri.getHost(), e.getMessage());
			return new Cached(null, "프로그램 정보 문서(" + uri.getHost() + ")를 읽지 못했어요. 잠시 뒤에 다시 해 주세요.", now + BAD_LIFE,
					true);
		}
		try {
			return new Cached(parse(url, text), null, now + GOOD_LIFE, false);
		}
		catch (OAuthError e) {
			log.warn("프로그램 정보 문서가 틀림: 호스트={} 이유={}", uri.getHost(), e.getMessage());
			return new Cached(null, "프로그램 정보 문서(" + uri.getHost() + ")가 틀렸어요. " + e.getMessage(), now + BAD_LIFE,
					false);
		}
	}

	/**
	 * 문서를 읽고 확인한다.
	 *
	 * @throws OAuthError 모양이 틀렸거나, client_id가 주소와 다르거나, 비밀 값을 쓰는 프로그램일 때
	 */
	static Document parse(String url, String text) {
		JsonNode root;
		try {
			root = JSON.readTree(text);
		}
		catch (JacksonException e) {
			throw OAuthError.invalidClientMetadata("JSON으로 읽지 못했어요.");
		}
		if (root == null || !root.isObject()) {
			throw OAuthError.invalidClientMetadata("JSON 객체가 아니에요.");
		}
		if (!root.path("client_id").isString() || !url.equals(root.path("client_id").asString())) {
			throw OAuthError.invalidClientMetadata("client_id가 문서 주소와 달라요.");
		}
		if (root.has("client_secret") || root.has("client_secret_expires_at")) {
			throw OAuthError.invalidClientMetadata("비밀 값이 있는 프로그램은 받지 않아요.");
		}
		JsonNode method = root.path("token_endpoint_auth_method");
		if (!method.isMissingNode() && !(method.isString() && "none".equals(method.asString()))) {
			throw OAuthError.invalidClientMetadata("token_endpoint_auth_method는 none만 받아요.");
		}
		Map<String, Object> types = new HashMap<>();
		types.put("grant_types", values(root.get("grant_types")));
		types.put("response_types", values(root.get("response_types")));
		AgentClientService.checkTypes(types);
		List<String> redirects = allowedRedirects(root.get("redirect_uris"));
		JsonNode name = root.path("client_name");
		return new Document(AgentClientService.name(name.isString() ? name.asString() : null), redirects);
	}

	private static List<String> allowedRedirects(JsonNode node) {
		if (node == null || !node.isArray()) {
			throw OAuthError.invalidClientMetadata("redirect_uris가 주소 목록이 아니에요.");
		}
		List<String> redirects = new ArrayList<>();
		for (JsonNode item : node) {
			if (item.isString() && OAuthRules.allowedRedirect(item.asString()) && !redirects.contains(item.asString())
					&& redirects.size() < REDIRECTS_MAX) {
				redirects.add(item.asString());
			}
		}
		if (redirects.isEmpty()) {
			throw OAuthError.invalidClientMetadata(
					"돌아갈 주소 가운데 받을 수 있는 것이 없어요. 이 컴퓨터의 http 주소나 Claude, Cursor 클라우드의 정해진 주소만 받아요.");
		}
		return redirects;
	}

	private static Object values(JsonNode node) {
		if (node == null || node.isNull()) {
			return null;
		}
		if (!node.isArray()) {
			return node.toString();
		}
		List<Object> out = new ArrayList<>();
		for (JsonNode item : node) {
			out.add(item.isString() ? item.asString() : item);
		}
		return out;
	}

	private synchronized Cached cached(String url, long now) {
		Cached found = this.cache.get(url);
		return (found == null || found.until() <= now) ? null : found;
	}

	private synchronized Cached lastGood(String url, long now) {
		Cached found = this.good.get(url);
		return (found == null || found.until() + STALE_LIFE <= now) ? null : found;
	}

	private synchronized void store(String url, Cached cached) {
		keep(this.cache, url, cached);
		if (cached.document() != null) {
			keep(this.good, url, cached);
		}
		else if (!cached.unread()) {
			this.good.remove(url);
		}
	}

	private static void keep(Map<String, Cached> map, String url, Cached cached) {
		map.put(url, cached);
		while (map.size() > CACHE_MAX) {
			map.remove(map.keySet().iterator().next());
		}
	}

	private synchronized boolean allowFetch(String source, long now) {
		this.fetches.values().removeIf(times -> {
			while (!times.isEmpty() && times.peekFirst() <= now - HOUR) {
				times.pollFirst();
			}
			return times.isEmpty();
		});
		Deque<Long> all = this.fetches.computeIfAbsent("", s -> new ArrayDeque<>());
		Deque<Long> mine = this.fetches.computeIfAbsent("from:" + source, s -> new ArrayDeque<>());
		if (all.size() >= FETCH_PER_HOUR || mine.size() >= FETCH_PER_SOURCE) {
			return false;
		}
		all.addLast(now);
		mine.addLast(now);
		return true;
	}

}
