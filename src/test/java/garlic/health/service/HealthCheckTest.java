package garlic.health.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

class HealthCheckTest {

	@Test
	void DB에_붙지_못하면_아니라고_답한다() throws SQLException {
		DataSource broken = mock(DataSource.class);
		when(broken.getConnection()).thenThrow(new SQLException("연결 거절"));

		assertThat(new HealthCheck(broken, new Hand()).up()).isFalse();
	}

	@Test
	void 몇_초_안에_다시_물으면_DB에_다시_묻지_않는다() throws SQLException {
		DataSource broken = mock(DataSource.class);
		when(broken.getConnection()).thenThrow(new SQLException("연결 거절"));
		Hand hand = new Hand();
		HealthCheck check = new HealthCheck(broken, hand);

		check.up();
		hand.pass(HealthCheck.KEEP.minusMillis(1));
		check.up();
		verify(broken, times(1)).getConnection();

		hand.pass(Duration.ofMillis(1));
		check.up();
		verify(broken, times(2)).getConnection();
	}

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

}
