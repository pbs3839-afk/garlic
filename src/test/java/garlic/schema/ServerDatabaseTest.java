package garlic.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import garlic.TestDb;
import garlic.claim.repository.ClaimRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = "garlic.tokens=")
class ServerDatabaseTest {

	private static final long H = 3600 * 1000L;

	private static final String OVERLAP = "겹침";

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Autowired
	private DataSource dataSource;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private TransactionTemplate transaction;

	@Autowired
	private ClaimRepository claims;

	@BeforeEach
	void 프로젝트를_만든다() {
		if (this.jdbc.queryForObject("SELECT count(*) FROM projects WHERE `key`='game'", Long.class) == 0) {
			TestDb.newProject(this.dataSource, "game", "게임 프로젝트");
		}
	}

	@Test
	void 변경_파일이_순서대로_적용되고_트리거는_없다() {
		assertThat(this.jdbc.queryForList(
				"SELECT concat(IFNULL(version, 'R'), ' ', script) FROM flyway_schema_history WHERE success=1 ORDER BY installed_rank",
				String.class))
			.containsExactly("0001 0001_init.sql", "0002 0002_work_claims.sql", "0003 0003_roles_for_all.sql",
					"0004 0004_setting_kind.sql", "0005 0005_members.sql", "0006 0006_users.sql",
					"0007 0007_login_sessions.sql", "0008 0008_spaces.sql", "0009 0009_project_space.sql",
					"0010 0010_members_link.sql", "0011 0011_project_people.sql", "0012 0012_invites.sql",
					"0013 0013_agent_tokens_per_device.sql", "0014 0014_project_label_history.sql",
					"0015 0015_reason_for_new_items.sql", "0016 0016_tasks.sql",
					"0017 0017_claim_task.sql", "0018 0018_log_task.sql", "0019 0019_agent_clients.sql",
					"0020 0020_agent_logins.sql", "0021 0021_claim_tool.sql", "0022 0022_log_tool.sql",
					"0023 0023_task_tools.sql", "0024 0024_triggers_to_java.sql", "0025 0025_drop_input_checks.sql",
					"0026 0026_project_close.sql", "0027 0027_user_google_accounts.sql", "0028 0028_user_leave.sql",
					"0029 0029_setting_watches.sql", "0030 0030_task_start_on.sql", "0031 0031_project_paths.sql",
					"0032 0032_setting_choices.sql", "0033 0033_skill_suggest.sql", "0034 0034_item_guards.sql",
					"0035 0035_rule_slips.sql", "0036 0036_github_webhook.sql",
					"0037 0037_daily_limit_indexes.sql", "0038 0038_history_changed_at.sql",
					"0039 0039_invite_email_erase.sql", "R R_app_grants.sql");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM information_schema.tables "
				+ "WHERE table_schema = database() AND table_name <> 'flyway_schema_history'", Long.class))
			.isEqualTo(28);
		assertThat(this.jdbc.queryForObject(
				"SELECT count(*) FROM information_schema.triggers WHERE trigger_schema = database()", Long.class))
			.isZero();
	}

	@Test
	void 서버는_MySQL_8_4이고_글자_비교는_대소문자를_구분한다() {
		assertThat(this.jdbc.queryForObject("SELECT version()", String.class)).startsWith("8.4.");
		assertThat(this.jdbc.queryForObject("SELECT @@collation_database", String.class))
			.isEqualTo("utf8mb4_0900_bin");
		assertThat(this.jdbc.queryForObject("SELECT @@sql_mode", String.class)).contains("STRICT_TRANS_TABLES");
		assertThat(this.jdbc.queryForList("SELECT DISTINCT collation_name FROM information_schema.columns "
				+ "WHERE table_schema = database() AND table_name <> 'flyway_schema_history' "
				+ "AND collation_name IS NOT NULL", String.class))
			.containsExactly("utf8mb4_0900_bin");
	}

	@Test
	void 없는_프로젝트를_가리키는_줄은_들어가지_않는다() {
		assertThatThrownBy(() -> this.jdbc.update(
				"INSERT INTO roles(project,`key`,label,updated_by,updated_at) VALUES ('nowhere','x','x','lead',1)"))
			.rootCause()
			.hasMessageContaining("foreign key constraint fails");
	}

	@Test
	void 묶음_안에서_하나가_거절되면_앞의_것도_되돌려진다() {
		long now = System.currentTimeMillis();
		long old = insertItem("쿠폰은 주문당 한 장", "valid", "lee", "human", "lee", null, now);
		long proposal = insertItem("쿠폰은 주문당 두 장까지", "review", "kim", "agent", null, old, now + 1);

		assertThatThrownBy(() -> this.transaction.executeWithoutResult(status -> {
			this.jdbc.update("UPDATE items SET status='retired', replaced_by=?, updated_at=?, updated_by='lee', "
					+ "updated_via='human' WHERE id=?", proposal, now + 2, old);
			this.jdbc.update("UPDATE items SET status='approved', updated_at=?, updated_by='lee', updated_via='human' "
					+ "WHERE id=?", now + 3, proposal);
		})).rootCause().hasMessageContaining("Check constraint");

		assertThat(this.jdbc.queryForObject("SELECT status FROM items WHERE id=?", String.class, old))
			.isEqualTo("valid");
		assertThat(this.jdbc.queryForObject("SELECT replaced_by FROM items WHERE id=?", Long.class, old)).isNull();
		assertThat(this.jdbc.queryForObject("SELECT status FROM items WHERE id=?", String.class, proposal))
			.isEqualTo("review");

		this.transaction.executeWithoutResult(status -> {
			this.jdbc.update("UPDATE items SET status='retired', replaced_by=?, updated_at=?, updated_by='lee', "
					+ "updated_via='human' WHERE id=?", proposal, now + 4, old);
			this.jdbc.update("UPDATE items SET status='valid', approved_by='lee', approved_at=?, updated_at=?, "
					+ "updated_by='lee', updated_via='human' WHERE id=?", now + 5, now + 5, proposal);
		});
		assertThat(this.jdbc.queryForObject("SELECT status FROM items WHERE id=?", String.class, old))
			.isEqualTo("retired");
		assertThat(this.jdbc.queryForObject("SELECT status FROM items WHERE id=?", String.class, proposal))
			.isEqualTo("valid");
	}

	@Test
	void 같은_순간에_겹치는_영역을_등록하면_하나만_들어간다() throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 20; round++) {
				String folder = "src/round" + round;
				CyclicBarrier start = new CyclicBarrier(2);
				Future<String> kim = pool.submit(() -> claim(start, "kim", "feat/kim-" + folder, folder));
				Future<String> lee = pool.submit(() -> claim(start, "lee", "feat/lee-" + folder, folder + "/file.txt"));

				List<String> outcomes = List.of(kim.get(30, TimeUnit.SECONDS), lee.get(30, TimeUnit.SECONDS));

				assertThat(outcomes).as("%d번째", round).filteredOn("등록됨"::equals).hasSize(1);
				assertThat(outcomes).as("%d번째", round).filteredOn(OVERLAP::equals).hasSize(1);
				assertThat(this.jdbc.queryForObject("SELECT count(*) FROM work_claims WHERE branch LIKE ?", Long.class,
						"feat/%-" + folder))
					.as("%d번째: 거절된 쪽의 표시는 남지 않는다", round)
					.isEqualTo(1);
			}
		}
		finally {
			pool.shutdownNow();
		}
	}

	private String claim(CyclicBarrier start, String author, String branch, String path) throws Exception {
		start.await(10, TimeUnit.SECONDS);
		long now = System.currentTimeMillis();
		try {
			this.transaction.executeWithoutResult(status -> {
				this.claims.prepare("game", now);
				if (this.claims.overlapping("game", 0, path, now).isPresent()) {
					throw new IllegalStateException(OVERLAP);
				}
				insertClaim(author, branch, path, now);
			});
			return "등록됨";
		}
		catch (RuntimeException e) {
			return NestedExceptionUtils.getMostSpecificCause(e).getMessage();
		}
	}

	private void insertClaim(String author, String branch, String path, long now) {
		this.jdbc.update("INSERT INTO work_claims(project,author,agent_role,branch,summary,created_at,expires_at) "
				+ "VALUES ('game',?,'backend',?,'동시 등록',?,?)", author, branch, now, now + H);
		Long id = this.jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
		this.jdbc.update("INSERT INTO work_claim_areas(claim_id,path) VALUES (?,?)", id, path);
	}

	private long insertItem(String title, String status, String author, String via, String approvedBy, Long replaces,
			long now) {
		this.jdbc.update("INSERT INTO items(project,title,kind,status,summary,author,via,approved_by,approved_at,"
				+ "created_at,updated_at,updated_by,updated_via,replaces) VALUES ('game',?,'contract',?,'요약',?,?,?,?,?,?,?,?,?)",
				title, status, author, via, approvedBy, (approvedBy != null) ? now : null, now, now, author, via,
				replaces);
		return this.jdbc.queryForObject("SELECT id FROM items WHERE title=?", Long.class, title);
	}

	@Test
	void 하루_한도를_세는_쿼리는_프로젝트와_만든_때_인덱스를_쓸_수_있다() {
		Map<String, String> counts = Map.of(
				"SELECT count(*) FROM items WHERE project = 'game' AND created_at >= 1", "idx_items_created",
				"SELECT count(*) FROM tasks WHERE project = 'game' AND created_at >= 1", "idx_tasks_created",
				"SELECT count(*) FROM work_claims WHERE project = 'game' AND created_at >= 1", "idx_claims_created",
				"SELECT count(*) FROM work_logs WHERE project = 'game' AND created_at >= 1", "idx_logs_created",
				"SELECT count(*) FROM users WHERE created_at >= 1", "idx_users_created");
		counts.forEach((sql, index) -> assertThat(
				String.valueOf(this.jdbc.queryForMap("EXPLAIN " + sql).get("possible_keys")))
			.as(sql)
			.contains(index));
	}

	@Test
	void 소식을_찾는_쿼리는_바뀐_때_인덱스를_쓸_수_있다() {
		Map<String, String> queries = Map.of(
				"SELECT h.id FROM item_history h JOIN items i ON i.id = h.item_id WHERE i.project = 'game' "
						+ "AND h.changed_at > 1 AND h.changed_at <= 2",
				"idx_item_history_changed",
				"SELECT h.id FROM task_history h JOIN tasks t ON t.id = h.task_id WHERE t.project = 'game' "
						+ "AND h.changed_at > 1 AND h.changed_at <= 2",
				"idx_task_history_changed");
		queries.forEach((sql, index) -> assertThat(this.jdbc.queryForList("EXPLAIN " + sql)
			.stream()
			.filter(row -> "h".equals(row.get("table")))
			.map(row -> String.valueOf(row.get("possible_keys")))).as(sql).singleElement().asString().contains(index));
	}

	@Test
	void 풀에서_연결을_꺼낼_수_있다() throws SQLException {
		try (Connection connection = this.dataSource.getConnection()) {
			assertThat(connection.isValid(2)).isTrue();
			assertThat(connection.getTransactionIsolation()).isEqualTo(Connection.TRANSACTION_REPEATABLE_READ);
		}
	}

}
