package garlic.member.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import garlic.TestDb;
import garlic.common.ApiError;
import garlic.login.dto.SignedIn;
import garlic.login.repository.UserRepository;
import garlic.login.service.AccountService;
import garlic.member.dto.OwnerChangeRequest;
import garlic.member.entity.SeatRole;
import garlic.member.repository.SeatRepository;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/** 주인을 넘기는 순간에 받을 사람이 나가는 경우. */
@SpringBootTest(properties = "garlic.tokens=")
class OwnerTransferTest {

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Autowired
	private MemberService members;

	@Autowired
	private AccountService accounts;

	@Autowired
	private UserRepository users;

	@Autowired
	private SeatRepository people;

	@Autowired
	private TransactionTemplate transaction;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private DataSource dataSource;

	private SignedIn person(String project, String name, String role) {
		long now = System.currentTimeMillis();
		String email = name + "@" + project + ".test";
		long id = this.users.insert("sub-" + email, email, name, now);
		this.people.insert(project, id, name, role, name, now);
		return new SignedIn(id, email, name, "", "");
	}

	/** 받을 사람이 나가는 일의 커밋을 늦춰 두고 그 사람에게 주인을 넘긴다. 넘기기의 결과(거절이면 그 오류)를 준다. */
	private Throwable transferWhile(String project, SignedIn boss, long seat, Runnable leaving) throws Exception {
		CountDownLatch left = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Future<?> first = pool.submit(() -> this.transaction.executeWithoutResult(tx -> {
				leaving.run();
				left.countDown();
				await(go);
			}));
			assertThat(left.await(30, TimeUnit.SECONDS)).isTrue();
			Future<Throwable> transfer = pool.submit(() -> catchThrowable(
					() -> this.members.transfer(boss, project, new OwnerChangeRequest(seat, project))));

			Thread.sleep(500);
			assertThat(transfer.isDone()).as("나가는 일이 잠금을 잡은 동안 넘기기는 기다린다").isFalse();

			go.countDown();
			first.get(30, TimeUnit.SECONDS);
			return transfer.get(30, TimeUnit.SECONDS);
		}
		finally {
			go.countDown();
			pool.shutdownNow();
		}
	}

	private void stillOwnedByBoss(String project, Throwable refused) {
		assertThat(refused).isInstanceOfSatisfying(ApiError.class, e -> assertThat(e.code()).isEqualTo("not_found"));
		assertThat(this.people.owner(project).orElseThrow().name()).isEqualTo("boss");
		assertThat(this.jdbc.queryForObject("SELECT status FROM project_people WHERE project = ? AND name = 'kim'",
				String.class, project)).isEqualTo("left");
	}

	@Test
	void 탈퇴하는_사람에게는_주인이_넘어가지_않는다() throws Exception {
		TestDb.newProject(this.dataSource, "handoff1", "넘기기 1");
		SignedIn boss = person("handoff1", "boss", SeatRole.OWNER);
		SignedIn kim = person("handoff1", "kim", SeatRole.MEMBER);
		long seat = this.people.seat("handoff1", kim.userId()).orElseThrow().id();

		stillOwnedByBoss("handoff1", transferWhile("handoff1", boss, seat, () -> this.accounts.leave(kim)));
	}

	@Test
	void 내보내는_사람에게는_주인이_넘어가지_않는다() throws Exception {
		TestDb.newProject(this.dataSource, "handoff2", "넘기기 2");
		SignedIn boss = person("handoff2", "boss", SeatRole.OWNER);
		SignedIn kim = person("handoff2", "kim", SeatRole.MEMBER);
		long seat = this.people.seat("handoff2", kim.userId()).orElseThrow().id();

		stillOwnedByBoss("handoff2", transferWhile("handoff2", boss, seat, () -> this.members.remove(boss, "handoff2", seat)));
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
