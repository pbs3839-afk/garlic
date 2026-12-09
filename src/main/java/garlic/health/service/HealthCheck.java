package garlic.health.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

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

	private volatile Answer last;

	public HealthCheck(DataSource dataSource, Clock clock) {
		this.jdbc = new JdbcTemplate(dataSource);
		this.jdbc.setQueryTimeout(QUERY_SECONDS);
		this.clock = clock;
	}

	// 로그인 없이 열리는 주소라 몇 초 안에 다시 물으면 DB에 다시 묻지 않고 같은 답을 준다.
	public boolean up() {
		Instant now = this.clock.instant();
		Answer seen = this.last;
		if (seen != null && now.isBefore(seen.at().plus(KEEP))) {
			return seen.up();
		}
		boolean up = askDatabase();
		this.last = new Answer(up, now);
		return up;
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
