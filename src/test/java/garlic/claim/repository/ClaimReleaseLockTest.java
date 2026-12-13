package garlic.claim.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import garlic.TestDb;
import garlic.TestItems;
import garlic.claim.dto.ClaimDto;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = "garlic.tokens=")
class ClaimReleaseLockTest {

	private static final long H = 3600 * 1000L;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Autowired
	private ClaimRepository claims;

	@Autowired
	private TransactionTemplate transaction;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private DataSource dataSource;

	@Test
	void 등록이_프로젝트를_잠근_동안에는_풀기가_기다려서_풀린_표시에_영역이_붙지_않는다() throws Exception {
		TestItems.twoProjects(this.jdbc, this.dataSource);
		long now = System.currentTimeMillis();
		long id = this.transaction.execute(tx -> {
			long made = this.claims.insert("game", "kim", "backend", "feat/lock", "잠금 시험", now, now + 4 * H);
			this.claims.addArea(made, "src/lock/a");
			return made;
		});
		CountDownLatch read = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			// claim_area처럼 프로젝트를 잠그고, 내 표시를 읽고, 잠시 멈췄다가 영역을 더한다. 만료 정리(prepare)의 줄 잠금에
			// 기대지 않으려고 프로젝트 잠금만 잡는다.
			Future<?> claiming = pool.submit(() -> this.transaction.executeWithoutResult(tx -> {
				this.claims.lockProject("game");
				ClaimDto mine = this.claims.liveMine("game", "kim", "feat/lock", now).orElseThrow();
				read.countDown();
				await(go);
				this.claims.addArea(mine.id(), "src/lock/b");
			}));
			assertThat(read.await(30, TimeUnit.SECONDS)).isTrue();
			Future<Integer> releasing = pool.submit(() -> this.claims.release("game", id, "kim", "manual", null, now));

			Thread.sleep(500);
			assertThat(releasing.isDone()).as("등록이 잠금을 잡은 동안 풀기는 기다린다").isFalse();

			go.countDown();
			claiming.get(30, TimeUnit.SECONDS);
			assertThat(releasing.get(30, TimeUnit.SECONDS)).isEqualTo(1);
		}
		finally {
			go.countDown();
			pool.shutdownNow();
		}
		assertThat(this.jdbc.queryForObject("SELECT status FROM work_claims WHERE id=?", String.class, id))
			.isEqualTo("released");
		assertThat(this.claims.areas(id)).containsExactly("src/lock/a", "src/lock/b");
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await(30, TimeUnit.SECONDS);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

}
