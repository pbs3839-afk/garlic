package garlic.search;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 검색 서버(저장소의 search/, 파이썬)를 부른다. 한국어 형태소 분석과 임베딩으로 글 묶음의 순서를 받는다.
 *
 * <p>주소(garlic.search.url, 환경 변수 GARLIC_SEARCH_URL)가 비어 있으면 꺼져 있고 부르지 않는다. 켜져 있어도 실패하면(연결 안 됨,
 * 시간 초과, 이상한 답) 빈 값을 돌려주고, 부르는 쪽은 지금까지의 방식으로 돌아간다. 실패한 뒤 잠시(down-time)는 부르지 않아서,
 * 서버가 죽어 있을 때 요청마다 시간 초과를 기다리지 않는다.
 *
 * <p>보내는 글은 Compose 안의 검색 서버로만 간다. 검색 서버는 글을 저장하지 않는다.
 */
@Component
public class SearchServer {

	/** 어디에 쓰는 순서인지. 검색 서버가 쓰임마다 "맞는다"고 볼 기준을 달리한다. */
	public enum Purpose {

		/** search_items. */
		SEARCH("search"),
		/** add_item 뒤의 비슷한 유효 항목. */
		SIMILAR("similar"),
		/** find_skills 후보 순서. 버리지 않고 모두 세운다. */
		SKILLS("skills");

		private final String key;

		Purpose(String key) {
			this.key = key;
		}

	}

	/** 순서를 정할 글 하나. id는 돌려받을 때 쓰는 이름이다. */
	public record Doc(String id, String text) {
	}

	/** 검색 서버가 받는 글 한 개의 길이 한도(search/garlic_search/app.py의 TEXT_MAX보다 작게). */
	public static final int TEXT_MAX = 5_000;

	/** 한 번에 보내는 글 수의 한도(app.py의 DOCS_MAX보다 작게). */
	public static final int DOCS_MAX = 500;

	/** 질문 길이의 한도(app.py의 QUERY_MAX보다 작게). */
	public static final int QUERY_MAX = 3_000;

	private static final Logger log = LoggerFactory.getLogger(SearchServer.class);

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final URI rank;

	private final Duration timeout;

	private final Duration downTime;

	private final HttpClient http;

	private final Clock clock;

	private volatile long downUntil;

	@Autowired
	public SearchServer(@Value("${garlic.search.url:}") String url,
			@Value("${garlic.search.timeout:1500ms}") Duration timeout,
			@Value("${garlic.search.down-time:30s}") Duration downTime, Clock clock) {
		this(url, timeout, downTime, clock,
				HttpClient.newBuilder().connectTimeout(Duration.ofMillis(500)).followRedirects(HttpClient.Redirect.NEVER).build());
	}

	SearchServer(String url, Duration timeout, Duration downTime, Clock clock, HttpClient http) {
		String base = (url == null) ? "" : url.strip();
		this.rank = base.isEmpty() ? null : URI.create(base.replaceAll("/+$", "") + "/v1/rank");
		this.timeout = timeout;
		this.downTime = downTime;
		this.clock = clock;
		this.http = http;
	}

	/** 주소가 적혀 있는지. 적혀 있지 않으면 부르는 쪽은 처음부터 지금까지의 방식만 쓴다. */
	public boolean enabled() {
		return this.rank != null;
	}

	/**
	 * 맞는 순서의 id를 받는다. 받은 글에 없는 id는 버린다. 꺼져 있거나 실패하면 빈 값이다. 빈 목록은 "맞는 글이 없다"는 답이다.
	 */
	public Optional<List<String>> rank(Purpose purpose, String query, List<Doc> docs, int limit) {
		if (!enabled() || this.clock.millis() < this.downUntil) {
			return Optional.empty();
		}
		if (docs.isEmpty()) {
			return Optional.of(List.of());
		}
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("purpose", purpose.key);
		body.put("query", cut(query, QUERY_MAX));
		body.put("limit", Math.max(1, Math.min(100, limit)));
		List<Map<String, String>> sent = new ArrayList<>();
		Set<String> ids = new HashSet<>();
		for (Doc doc : docs.subList(0, Math.min(DOCS_MAX, docs.size()))) {
			if (ids.add(doc.id())) {
				sent.add(Map.of("id", doc.id(), "text", cut(doc.text(), TEXT_MAX)));
			}
		}
		body.put("documents", sent);
		try {
			HttpRequest request = HttpRequest.newBuilder(this.rank)
				.timeout(this.timeout)
				.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body), StandardCharsets.UTF_8))
				.build();
			HttpResponse<String> response = this.http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			if (response.statusCode() != 200) {
				return down("응답 코드 " + response.statusCode());
			}
			JsonNode results = JSON.readTree(response.body()).path("results");
			if (!results.isArray()) {
				return down("results가 없는 답");
			}
			List<String> order = new ArrayList<>();
			for (JsonNode result : results) {
				String id = result.path("id").asString("");
				if (ids.contains(id) && !order.contains(id)) {
					order.add(id);
				}
			}
			return Optional.of(order);
		}
		catch (IOException | RuntimeException e) {
			return down(e.getClass().getSimpleName());
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return Optional.empty();
		}
	}

	private Optional<List<String>> down(String why) {
		boolean first = this.clock.millis() >= this.downUntil;
		this.downUntil = this.clock.millis() + this.downTime.toMillis();
		if (first) {
			// 글이나 질문은 남기지 않는다. 쉬는 동안에는 다시 남기지 않는다.
			log.warn("검색 서버를 부르지 못해 {}초 동안 지금까지의 검색을 쓴다: {}", this.downTime.toSeconds(), why);
		}
		return Optional.empty();
	}

	private static String cut(String text, int max) {
		if (text == null) {
			return "";
		}
		return (text.codePointCount(0, text.length()) <= max) ? text : text.substring(0, text.offsetByCodePoints(0, max));
	}

}
