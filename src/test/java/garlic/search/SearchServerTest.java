package garlic.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import garlic.search.FakeSearchServer.Answer;
import garlic.search.SearchServer.Doc;
import garlic.search.SearchServer.Purpose;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class SearchServerTest {

	private final FakeSearchServer fake = new FakeSearchServer();

	private final MutableClock clock = new MutableClock();

	private static final List<Doc> DOCS = List.of(new Doc("1", "점심 메뉴"), new Doc("2", "배포를 금요일에 하지 않는다"));

	@AfterEach
	void close() {
		this.fake.close();
	}

	private SearchServer server(String url) {
		return new SearchServer(url, Duration.ofMillis(500), Duration.ofSeconds(30), this.clock);
	}

	@Test
	void 주소가_비어_있으면_꺼져_있고_부르지_않는다() {
		SearchServer off = server(" ");
		assertThat(off.enabled()).isFalse();
		assertThat(off.rank(Purpose.SEARCH, "배포", DOCS, 5)).isEmpty();
		assertThat(this.fake.requests).isEmpty();
	}

	@Test
	void 받은_순서대로_id를_주고_보내지_않은_id와_겹친_id는_버린다() {
		this.fake.answer = request -> Answer.ids("2", "9", "2", "1");
		SearchServer on = server(this.fake.url() + "/");

		assertThat(on.rank(Purpose.SEARCH, "배포는", DOCS, 5)).contains(List.of("2", "1"));

		assertThat(this.fake.requests).hasSize(1);
		var request = this.fake.requests.get(0);
		assertThat(request.get("purpose").asString()).isEqualTo("search");
		assertThat(request.get("query").asString()).isEqualTo("배포는");
		assertThat(request.get("limit").asInt()).isEqualTo(5);
		assertThat(request.get("documents").get(1).get("text").asString()).isEqualTo("배포를 금요일에 하지 않는다");
	}

	@Test
	void 빈_결과는_맞는_글이_없다는_답이다() {
		assertThat(server(this.fake.url()).rank(Purpose.SIMILAR, "x", DOCS, 5)).contains(List.of());
	}

	@Test
	void 글이_없으면_부르지_않고_빈_결과다() {
		assertThat(server(this.fake.url()).rank(Purpose.SKILLS, "x", List.of(), 5)).contains(List.of());
		assertThat(this.fake.requests).isEmpty();
	}

	@Test
	void 실패하면_빈_값이고_쉬는_동안은_부르지_않다가_지나면_다시_부른다() {
		this.fake.answer = request -> Answer.status(500);
		SearchServer on = server(this.fake.url());

		assertThat(on.rank(Purpose.SEARCH, "배포", DOCS, 5)).isEmpty();
		assertThat(on.rank(Purpose.SEARCH, "배포", DOCS, 5)).isEmpty();
		assertThat(this.fake.requests).hasSize(1);

		this.fake.answer = request -> Answer.ids("1");
		this.clock.add(Duration.ofSeconds(31));
		assertThat(on.rank(Purpose.SEARCH, "배포", DOCS, 5)).contains(List.of("1"));
		assertThat(this.fake.requests).hasSize(2);
	}

	@Test
	void 느리거나_이상한_답이거나_닿지_않으면_빈_값이다() {
		this.fake.answer = request -> new Answer(200, "{}", 2_000);
		assertThat(server(this.fake.url()).rank(Purpose.SEARCH, "q", DOCS, 5)).isEmpty();

		this.fake.answer = request -> new Answer(200, "not json", 0);
		assertThat(server(this.fake.url()).rank(Purpose.SEARCH, "q", DOCS, 5)).isEmpty();

		this.fake.answer = request -> new Answer(200, "{\"results\":{}}", 0);
		assertThat(server(this.fake.url()).rank(Purpose.SEARCH, "q", DOCS, 5)).isEmpty();

		String closed = this.fake.url();
		this.fake.close();
		assertThat(server(closed).rank(Purpose.SEARCH, "q", DOCS, 5)).isEqualTo(Optional.empty());
	}

	@Test
	void 헤더만_오고_본문이_늦어도_제한에서_물러난다() {
		this.fake.answer = request -> new Answer(200, Answer.ids("1").body(), -2_000);

		long started = System.nanoTime();
		assertThat(server(this.fake.url()).rank(Purpose.SEARCH, "q", DOCS, 5)).isEmpty();
		assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofMillis(1_800));
	}

	@Test
	void 긴_글과_많은_글은_한도까지만_보낸다() {
		List<Doc> many = new java.util.ArrayList<>();
		for (int i = 0; i < SearchServer.DOCS_MAX + 20; i++) {
			many.add(new Doc(Integer.toString(i), "가".repeat(SearchServer.TEXT_MAX + 10)));
		}
		server(this.fake.url()).rank(Purpose.SEARCH, "q".repeat(SearchServer.QUERY_MAX + 5), many, 500);

		var request = this.fake.requests.get(0);
		assertThat(request.get("documents").size()).isEqualTo(SearchServer.DOCS_MAX);
		assertThat(request.get("documents").get(0).get("text").asString()).hasSize(SearchServer.TEXT_MAX);
		assertThat(request.get("query").asString()).hasSize(SearchServer.QUERY_MAX);
		assertThat(request.get("limit").asInt()).isEqualTo(100);
	}

	private static final class MutableClock extends Clock {

		private Instant now = Instant.parse("2026-12-13T00:00:00Z");

		void add(Duration duration) {
			this.now = this.now.plus(duration);
		}

		@Override
		public ZoneOffset getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(java.time.ZoneId zone) {
			return this;
		}

		@Override
		public Instant instant() {
			return this.now;
		}

	}

}
