package garlic.agentlogin.service;

import static org.assertj.core.api.Assertions.assertThat;

import garlic.TestDb;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest
class AgentClientCapacityTest {

	private static final long HOUR = 3600_000L;

	private static final String DIGITS = "(SELECT 0 d UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 "
			+ "UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9)";

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Autowired
	private AgentClientService clients;

	@Autowired
	private JdbcTemplate jdbc;

	@BeforeEach
	void clear() {
		this.jdbc.update("DELETE FROM agent_clients WHERE client_id LIKE 'capacity-test-%'");
	}

	@Test
	void 토큰을_한_번도_받지_않은_오래된_등록은_자리를_채우지_않는다() {
		long now = System.currentTimeMillis();
		insert("old", AgentClientService.MAX_CLIENTS, now - 2 * HOUR);

		assertThat(this.clients.full(now)).isFalse();

		insert("new", AgentClientService.MAX_CLIENTS, now - 60_000L);

		assertThat(this.clients.full(now)).isTrue();
	}

	@Test
	void 하루_안에_만든_등록이_상한에_닿으면_쓰지_않는_등록이라도_받지_않는다() {
		long now = System.currentTimeMillis();
		// 하루보다 앞에 만든 등록은 상한에 세지 않는다. 누가 상한을 채워도 새 등록이 막히는 것은 하루를 넘지 않는다.
		insert("stale", AgentClientService.MAX_CLIENTS, now - 25 * HOUR);
		for (int i = 0; i < AgentClientService.MAX_CREATED / AgentClientService.MAX_CLIENTS - 1; i++) {
			insert("idle" + i, AgentClientService.MAX_CLIENTS, now - 2 * HOUR);
		}

		assertThat(this.clients.full(now)).isFalse();

		insert("idle-last", AgentClientService.MAX_CLIENTS, now - 2 * HOUR);

		assertThat(this.clients.full(now)).isTrue();
	}

	@Test
	void 상한을_채운_등록도_하루가_지나면_더는_막지_않는다() {
		long now = System.currentTimeMillis();
		for (int i = 0; i < AgentClientService.MAX_CREATED / AgentClientService.MAX_CLIENTS; i++) {
			insert("burst" + i, AgentClientService.MAX_CLIENTS, now - 2 * HOUR);
		}

		assertThat(this.clients.full(now)).isTrue();
		assertThat(this.clients.full(now + AgentClientService.CREATED_WINDOW - HOUR)).isFalse();
	}

	/** 등록 count개를 한 번에 넣는다. 만든 때와 쓴 때는 모두 at이다. */
	private void insert(String tag, int count, long at) {
		this.jdbc.update("INSERT INTO agent_clients(client_id,name,redirect_uris,source,created_at,last_used_at) "
				+ "SELECT CONCAT('capacity-test-" + tag + "-', LPAD(a.d*1000+b.d*100+c.d*10+e.d, 6, '0')), 'test', "
				+ "'http://127.0.0.1/callback', 'test', ?, ? FROM " + DIGITS + " a, " + DIGITS + " b, " + DIGITS + " c, "
				+ DIGITS + " e WHERE a.d*1000+b.d*100+c.d*10+e.d < ?", at, at, count);
	}

}
