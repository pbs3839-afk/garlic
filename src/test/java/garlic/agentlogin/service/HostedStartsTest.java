package garlic.agentlogin.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;

class HostedStartsTest {

	private static final HostedService C = HostedService.CLAUDE;

	private static final class Hand extends Clock {

		private long now = 1_800_000_000_000L;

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

	@Test
	void 누른_사람과_프로젝트와_서비스에만_10분_동안_한_번_쓰인다() {
		Hand clock = new Hand();
		HostedStarts starts = new HostedStarts(clock);

		assertThat(starts.start(1, "game", C)).isEqualTo(clock.now + HostedStarts.LIFE);
		assertThat(starts.ready(1, "game", C, clock.now)).isTrue();
		assertThat(starts.ready(2, "game", C, clock.now)).isFalse();
		assertThat(starts.ready(1, "shop", C, clock.now)).isFalse();
		assertThat(starts.ready(1, "game", HostedService.CURSOR, clock.now)).isFalse();
		assertThat(starts.take(2, "game", C, clock.now)).isFalse();
		assertThat(starts.ready(1, "game", C, clock.now)).isTrue();

		assertThat(starts.take(1, "game", C, clock.now)).isTrue();
		assertThat(starts.take(1, "game", C, clock.now)).isFalse();
		assertThat(starts.ready(1, "game", C, clock.now)).isFalse();
	}

	@Test
	void 누르기_전에_만든_요청에는_쓸_수_없다() {
		Hand clock = new Hand();
		HostedStarts starts = new HostedStarts(clock);
		long before = clock.now - 1;
		starts.start(1, "game", C);

		assertThat(starts.ready(1, "game", C, before)).isFalse();
		assertThat(starts.take(1, "game", C, before)).isFalse();
		assertThat(starts.take(1, "game", C, clock.now)).isTrue();
	}

	@Test
	void 누른_지_10분이_지나면_쓸_수_없다() {
		Hand clock = new Hand();
		HostedStarts starts = new HostedStarts(clock);
		starts.start(1, "game", C);

		clock.now += HostedStarts.LIFE - 1;
		assertThat(starts.ready(1, "game", C, clock.now)).isTrue();
		clock.now += 1;
		assertThat(starts.ready(1, "game", C, clock.now)).isFalse();
		assertThat(starts.take(1, "game", C, clock.now)).isFalse();
	}

	@Test
	void 다시_누르면_그때부터_10분이다() {
		Hand clock = new Hand();
		HostedStarts starts = new HostedStarts(clock);
		starts.start(1, "game", C);
		clock.now += HostedStarts.LIFE - 1000;
		starts.start(1, "game", C);
		clock.now += 2000;

		assertThat(starts.take(1, "game", C, clock.now)).isTrue();
	}

}
