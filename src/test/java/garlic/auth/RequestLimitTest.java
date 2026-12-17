package garlic.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;

/**
 * 토큰 하나의 분당 요청 수를 세는 규칙. DB 없이 돈다.
 */
class RequestLimitTest {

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

	@Test
	void 한도만큼_받고_넘으면_다시_찰_때까지_남은_초를_알려_준다() {
		RequestLimit limit = new RequestLimit(this.clock, 300);
		for (int i = 0; i < 300; i++) {
			assertThat(limit.take("member:1")).as("%d번째", i + 1).isZero();
		}

		// 1분에 300번 차므로 하나가 다시 차는 데 0.2초가 걸린다. 초로 올려서 1초다.
		assertThat(limit.take("member:1")).isEqualTo(1);
		assertThat(limit.take("member:2")).as("다른 토큰은 따로 센다").isZero();
		assertThat(limit.take("login:1")).as("로그인 토큰도 따로 센다").isZero();

		this.clock.pass(Duration.ofMillis(200));
		assertThat(limit.take("member:1")).isZero();
		assertThat(limit.take("member:1")).isEqualTo(1);

		this.clock.pass(Duration.ofMinutes(1));
		for (int i = 0; i < 300; i++) {
			assertThat(limit.take("member:1")).as("1분 뒤 %d번째", i + 1).isZero();
		}
		assertThat(limit.take("member:1")).isPositive();
	}

	@Test
	void 한도가_작으면_기다릴_초가_길어진다() {
		RequestLimit limit = new RequestLimit(this.clock, 3);
		for (int i = 0; i < 3; i++) {
			assertThat(limit.take("member:1")).isZero();
		}

		assertThat(limit.take("member:1")).isEqualTo(20);
	}

	@Test
	void 영이면_세지_않는다() {
		RequestLimit limit = new RequestLimit(this.clock, 0);
		for (int i = 0; i < 1000; i++) {
			assertThat(limit.take("member:1")).isZero();
		}
	}

}
