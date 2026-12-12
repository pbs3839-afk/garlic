package garlic.claim.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import garlic.TestDb;
import garlic.TestItems;
import garlic.auth.Caller;
import garlic.claim.dto.ClaimCheckRequest;
import garlic.claim.dto.ClaimCheckResponse;
import garlic.claim.repository.ClaimRepository;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 파일 수정 전 확인(claims/check)이 내 표시의 만료를 늘릴 때 claim_area, log_work와 같은 순서로 잠그는지 본다.
 * 부하 시험(docs/load-test.md)에서 확인이 표시 줄을 먼저 잠그고, claim_area가 프로젝트 줄과 만료 정리의 인덱스를 먼저
 * 잠가서 서로 기다리다 교착(1213)이 났다.
 */
@SpringBootTest(properties = "garlic.tokens=")
class ClaimCheckLockTest {

	private static final long H = 3600 * 1000L;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Autowired
	private ClaimRepository claims;

	@Autowired
	private ClaimCheckService checks;

	@Autowired
	private TransactionTemplate transaction;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private DataSource dataSource;

	@Test
	void 확인이_만료를_늘릴_때_claim_area가_잡은_프로젝트_잠금을_기다리고_교착_없이_끝난다() throws Exception {
		TestItems.twoProjects(this.jdbc, this.dataSource);
		long now = System.currentTimeMillis();
		// 내 표시. 15분 남아서 확인이 한 시간으로 늘린다.
		long mine = this.transaction.execute(tx -> {
			long made = this.claims.insert("game", "kim", "backend", "feat/dl", "교착 시험", now - H, now + H / 4);
			this.claims.addArea(made, "src/dl");
			return made;
		});
		// 남의 만료된 표시. claim_area의 만료 정리가 이것을 고친다.
		this.transaction.executeWithoutResult(tx -> {
			long old = this.claims.insert("game", "lee", "backend", "feat/old", "만료된 표시", now - 3 * H, now - 2 * H);
			this.claims.addArea(old, "src/old");
		});

		CountDownLatch swept = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			// claim_area처럼 프로젝트를 잠그고 잠시 멈췄다가 같은 표시의 만료를 늘린다. 표시 줄은 아직 잠그지 않는다.
			Future<Integer> claiming = pool.submit(() -> this.transaction.execute(tx -> {
				this.claims.lockProject("game");
				swept.countDown();
				sleep(700);
				return this.claims.extend(mine, now + 2 * H, now);
			}));
			assertThat(swept.await(30, TimeUnit.SECONDS)).isTrue();
			Future<ClaimCheckResponse> checking = pool
				.submit(() -> this.checks.check(new Caller("kim", "game"), new ClaimCheckRequest("src/dl/a.ts", "feat/dl")));

			Thread.sleep(300);
			assertThat(checking.isDone()).as("claim_area가 프로젝트를 잠근 동안 확인의 만료 늘리기는 기다린다").isFalse();

			assertThat(claiming.get(30, TimeUnit.SECONDS)).as("claim_area 쪽이 교착으로 지지 않는다").isEqualTo(1);
			ClaimCheckResponse checked = checking.get(30, TimeUnit.SECONDS);
			assertThat(checked.result()).isEqualTo("mine");
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(this.jdbc.queryForObject("SELECT expires_at FROM work_claims WHERE id = ?", Long.class, mine))
			.isGreaterThanOrEqualTo(now + 2 * H);
	}

	@Test
	void 확인과_claim_area가_동시에_몰려도_확인이_교착으로_실패하지_않는다() throws Exception {
		TestItems.twoProjects(this.jdbc, this.dataSource);
		long start = System.currentTimeMillis();
		int agents = 4;
		long[] ids = new long[agents];
		for (int i = 0; i < agents; i++) {
			int n = i;
			ids[i] = this.transaction.execute(tx -> {
				long made = this.claims.insert("game", "kim", "backend", "feat/s" + n, "몰림 시험", start - H, start + H);
				this.claims.addArea(made, "src/s" + n);
				return made;
			});
		}
		ExecutorService pool = Executors.newFixedThreadPool(agents * 2);
		java.util.List<Future<?>> work = new java.util.ArrayList<>();
		java.util.concurrent.atomic.AtomicInteger round = new java.util.concurrent.atomic.AtomicInteger();
		long until = start + 4000;
		try {
			for (int i = 0; i < agents; i++) {
				int n = i;
				// claim_area처럼: 프로젝트 잠금, 만료 정리, 새 표시(곧 만료), 내 표시 늘리기.
				work.add(pool.submit(() -> {
					while (System.currentTimeMillis() < until) {
						long now = System.currentTimeMillis();
						int r = round.incrementAndGet();
						this.transaction.executeWithoutResult(tx -> {
							this.claims.prepare("game", now);
							long made = this.claims.insert("game", "lee", "backend", "feat/x" + r, "곧 만료", now, now + 5);
							this.claims.addArea(made, "src/x" + r);
							this.claims.extend(ids[n], now + 2 * H, now);
						});
					}
					return null;
				}));
				// claims/check처럼: 내 표시 안의 파일을 확인한다. 만료를 앞당겨 두어 확인이 매번 늘리게 한다.
				work.add(pool.submit(() -> {
					while (System.currentTimeMillis() < until) {
						// 시험이 만료를 앞당기는 것도 같은 순서(프로젝트 잠금 먼저)로 한다.
						this.transaction.executeWithoutResult(tx -> {
							this.claims.lockProject("game");
							this.jdbc.update("UPDATE work_claims SET expires_at = ? WHERE id = ?", System.currentTimeMillis() + H,
									ids[n]);
						});
						ClaimCheckResponse checked = this.checks.check(new Caller("kim", "game"),
								new ClaimCheckRequest("src/s" + n + "/a.ts", "feat/s" + n));
						assertThat(checked.result()).isEqualTo("mine");
					}
					return null;
				}));
			}
			for (Future<?> one : work) {
				one.get(60, TimeUnit.SECONDS);
			}
		}
		finally {
			pool.shutdownNow();
		}
	}

	@Test
	void 늘리기가_겹쳐도_만료가_짧아지지_않고_만든_때부터_24시간을_넘지_않는다() {
		TestItems.twoProjects(this.jdbc, this.dataSource);
		long now = System.currentTimeMillis();
		long id = this.transaction.execute(
				tx -> this.claims.insert("game", "kim", "backend", "feat/greatest", "늘리기 순서 시험", now - H, now + H));

		// 먼저 끝난 늘리기가 세 시간 뒤로, 늦게 끝난 늘리기가 두 시간 뒤로 쓴다.
		assertThat(this.claims.extend(id, now + 3 * H, now)).isEqualTo(1);
		assertThat(this.claims.extend(id, now + 2 * H, now)).as("표시는 살아 있으니 맞은 줄은 있다").isEqualTo(1);
		assertThat(this.jdbc.queryForObject("SELECT expires_at FROM work_claims WHERE id = ?", Long.class, id))
			.isEqualTo(now + 3 * H);

		assertThat(this.claims.extend(id, now - H + 24 * H + 1, now)).as("만든 때부터 24시간을 넘기지 않는다").isZero();
		assertThat(this.jdbc.queryForObject("SELECT expires_at FROM work_claims WHERE id = ?", Long.class, id))
			.isEqualTo(now + 3 * H);
	}

	private static void sleep(long millis) {
		try {
			Thread.sleep(millis);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

}
