package garlic.login.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;

class LoginRefusalsTest {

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

	private final LoginRefusals refusals = new LoginRefusals(this.clock);

	@Test
	void 넣은_브라우저만_한_번_꺼낸다() {
		assertThat(this.refusals.put("browser-hash-kim", "not_invited", "초대받지 않았다.")).isTrue();
		assertThat(this.refusals.take("browser-hash-lee")).isEmpty();
		assertThat(this.refusals.take("browser-hash-kim")).hasValueSatisfying(r -> {
			assertThat(r.code()).isEqualTo("not_invited");
			assertThat(r.message()).isEqualTo("초대받지 않았다.");
		});
		assertThat(this.refusals.take("browser-hash-kim")).isEmpty();
	}

	@Test
	void 이분이_지나면_꺼내지_못한다() {
		this.refusals.put("browser-hash-kim", "busy", "같은 계정으로 동시에 로그인했다.");
		this.clock.pass(Duration.ofMinutes(2));
		assertThat(this.refusals.take("browser-hash-kim")).isEmpty();

		this.refusals.put("browser-hash-lee", "busy", "같은 계정으로 동시에 로그인했다.");
		this.clock.pass(Duration.ofSeconds(119));
		assertThat(this.refusals.take("browser-hash-lee")).isPresent();
	}

	@Test
	void 너무_많이_쌓이면_새_이유를_받지_않고_기한이_지난_것은_치운다() {
		for (int i = 0; i < 10_000; i++) {
			assertThat(this.refusals.put("browser-hash-" + i, "not_invited", "초대받지 않았다.")).isTrue();
		}
		assertThat(this.refusals.put("browser-hash-new", "not_invited", "초대받지 않았다.")).isFalse();
		this.clock.pass(Duration.ofMinutes(2));
		assertThat(this.refusals.put("browser-hash-new", "not_invited", "초대받지 않았다.")).isTrue();
	}

}
