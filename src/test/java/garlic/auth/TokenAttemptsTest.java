package garlic.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;

/**
 * 토큰을 틀린 횟수를 세는 규칙. DB 없이 돈다.
 */
class TokenAttemptsTest {

	private static final String A = "203.0.113.7";

	private static final String B = "203.0.113.8";

	/** 시험이 손으로 돌리는 시계. */
	private static final class Hand extends Clock {

		private long now = 1_800_000_000_000L;

		void pass(Duration time) {
			this.now += time.toMillis();
		}

		@Override
		public long millis() {
			return this.now;
		}

		@Override
		public Instant instant() {
			return Instant.ofEpochMilli(this.now);
		}

		@Override
		public ZoneId getZone() {
			return ZoneId.of("UTC");
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}

	}

	private final Hand clock = new Hand();

	private TokenAttempts limit(int max) {
		return new TokenAttempts(this.clock, max, Duration.ofMinutes(15), Duration.ofMinutes(15));
	}

	@Test
	void 정한_횟수만큼_틀리면_그때부터_막고_남은_시간을_알려_준다() {
		TokenAttempts attempts = limit(3);

		assertThat(attempts.failed(A)).isFalse();
		assertThat(attempts.failed(A)).isFalse();
		assertThat(attempts.blockedSeconds(A)).isZero();
		assertThat(attempts.failed(A)).isTrue();

		assertThat(attempts.blockedSeconds(A)).isEqualTo(900);
		this.clock.pass(Duration.ofMinutes(10).plusMillis(1));
		assertThat(attempts.blockedSeconds(A)).isEqualTo(300);
	}

	@Test
	void 다른_곳은_따로_센다() {
		TokenAttempts attempts = limit(2);

		attempts.failed(A);
		attempts.failed(A);

		assertThat(attempts.blockedSeconds(A)).isPositive();
		assertThat(attempts.blockedSeconds(B)).isZero();
		assertThat(attempts.failed(B)).isFalse();
	}

	@Test
	void 막는_시간이_지나면_풀리고_처음부터_다시_센다() {
		TokenAttempts attempts = limit(2);
		attempts.failed(A);
		attempts.failed(A);

		this.clock.pass(Duration.ofMinutes(15));

		assertThat(attempts.blockedSeconds(A)).isZero();
		assertThat(attempts.failed(A)).isFalse();
		assertThat(attempts.failed(A)).isTrue();
	}

	@Test
	void 세는_시간이_지나면_앞의_횟수는_버린다() {
		TokenAttempts attempts = limit(3);
		attempts.failed(A);
		attempts.failed(A);

		this.clock.pass(Duration.ofMinutes(15));

		assertThat(attempts.failed(A)).isFalse();
		assertThat(attempts.failed(A)).isFalse();
		assertThat(attempts.failed(A)).isTrue();
	}

	@Test
	void 세는_시간_안에서는_띄엄띄엄_틀려도_쌓인다() {
		TokenAttempts attempts = limit(3);
		attempts.failed(A);
		this.clock.pass(Duration.ofMinutes(7));
		attempts.failed(A);
		this.clock.pass(Duration.ofMinutes(7));

		assertThat(attempts.failed(A)).isTrue();
	}

	@Test
	void 횟수가_0이면_제한을_끈다() {
		TokenAttempts attempts = limit(0);

		for (int i = 0; i < 100; i++) {
			assertThat(attempts.failed(A)).isFalse();
		}
		assertThat(attempts.blockedSeconds(A)).isZero();
	}

	@Test
	void IPv6은_앞의_64비트가_같으면_한_곳으로_센다() {
		TokenAttempts attempts = limit(2);

		attempts.failed("2001:db8:1:2::1");
		assertThat(attempts.failed("2001:db8:1:2:aaaa:bbbb:cccc:dddd")).isTrue();

		assertThat(attempts.blockedSeconds("2001:DB8:1:2::99")).isPositive();
		assertThat(attempts.blockedSeconds("2001:db8:1:3::1")).isZero();
		assertThat(TokenAttempts.source("2001:db8:1:2::1")).isEqualTo("2001:db8:1:2::/64");
		assertThat(TokenAttempts.source("fe80::1%eth0")).isEqualTo("fe80:0:0:0::/64");
		assertThat(TokenAttempts.source("::ffff:203.0.113.7")).isEqualTo(A);
		assertThat(TokenAttempts.source(A)).isEqualTo(A);
		// 주소가 아닌 글자는 이름을 찾으러 나가지 않고 그대로 쓴다.
		assertThat(TokenAttempts.source("not-an-address:1")).isEqualTo("not-an-address:1");
		assertThat(TokenAttempts.source(null)).isEqualTo("unknown");
	}

	@Test
	void 기억하는_곳이_가득_차면_끝난_것을_지우고_그래도_넘치면_새로_온_곳은_세지_않는다() {
		TokenAttempts attempts = limit(1);
		for (int i = 0; i < TokenAttempts.MAX_SOURCES; i++) {
			attempts.failed("10." + (i >> 16) + "." + ((i >> 8) & 255) + "." + (i & 255));
		}

		// 가득 찼고 모두 막혀 있는 동안에는 새로 온 곳을 세지 않는다.
		assertThat(attempts.failed(A)).isFalse();
		assertThat(attempts.blockedSeconds(A)).isZero();
		assertThat(attempts.blockedSeconds("10.0.0.1")).isPositive();

		// 막힌 시간과 세는 시간이 지나면 자리가 난다.
		this.clock.pass(Duration.ofMinutes(31));
		assertThat(attempts.failed(A)).isTrue();
	}

}
