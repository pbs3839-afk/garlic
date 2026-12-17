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

/**
 * 서버가 살아 있는지 /healthz에 답한다. DB에 SELECT 1을 보내 붙는지 본다.
 */
@Service
public class HealthCheck {

	private static final Logger log = LoggerFactory.getLogger(HealthCheck.class);

	// 직전 답을 다시 쓰는 시간
	static final Duration KEEP = Duration.ofSeconds(5);

	// DB가 이 안에 답하지 않으면 죽은 것으로 본다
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
		// 몇 초 안에 받은 답이 있으면 그대로 준다
		Answer seen = this.last;
		if (seen != null && this.clock.instant().isBefore(seen.at().plus(KEEP))) {
			return seen.up();
		}

		// 다른 요청이 묻는 중이면 기다리지 않고 직전 답을 준다
		if (!this.asking.compareAndSet(false, true)) {
			return seen != null && seen.up();
		}

		// 내가 묻는다. 답을 시각과 같이 남기고, 끝나면 묻는 중 표시를 푼다
		try {
			boolean up = askDatabase();
			this.last = new Answer(up, this.clock.instant());
			return up;
		}
		finally {
			this.asking.set(false);
		}
	}

	// DB에 붙지 못하거나 시간이 다 되면 false다. 원인은 로그에만 남긴다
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
