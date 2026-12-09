package garlic.health.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class HealthCheck {

	private static final Logger log = LoggerFactory.getLogger(HealthCheck.class);

	static final Duration KEEP = Duration.ofSeconds(5);

	private static final int QUERY_SECONDS = 2;

	private final JdbcTemplate jdbc;

	private final Clock clock;

	private final AtomicBoolean asking = new AtomicBoolean();

	private volatile Answer last;

	public HealthCheck(DataSource dataSource, Clock clock) {
		this.jdbc = new JdbcTemplate(dataSource);
		this.jdbc.setQueryTimeout(QUERY_SECONDS);
		this.clock = clock;
	}

	// 로그인 없이 열리는 주소라 DB에는 한 번에 하나만 묻는다. 답을 받은 뒤 몇 초 안에 다시 오거나,
	// 다른 요청이 묻는 중에 오면 DB에 묻지 않고 직전 답을 준다(직전 답이 없으면 아니라고 답한다).
	public boolean up() {
		Answer seen = this.last;
		if (seen != null && this.clock.instant().isBefore(seen.at().plus(KEEP))) {
			return seen.up();
		}
		if (!this.asking.compareAndSet(false, true)) {
			return seen != null && seen.up();
		}
		try {
			boolean up = askDatabase();
			this.last = new Answer(up, this.clock.instant());
			return up;
		}
		finally {
			this.asking.set(false);
		}
	}

	private boolean askDatabase() {
		try {
			Integer one = this.jdbc.queryForObject("SELECT 1", Integer.class);
			return Integer.valueOf(1).equals(one);
		}
		catch (DataAccessException e) {
			log.warn("상태 확인에서 DB에 붙지 못했다: {}", e.getClass().getSimpleName());
			return false;
		}
	}

	private record Answer(boolean up, Instant at) {
	}

}
