package garlic.project.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import garlic.TestDb;
import garlic.auth.Tokens;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** 배포한 서버처럼 계정을 나눈 DB에서 본다. 서버 계정으로는 지우지 못하고 변경 파일을 적용하는 계정으로만 지운다. */
@SpringBootTest
class ClosedProjectPurgeTest {

	private static final long DAY = 24 * 3600 * 1000L;

	private static TestDb.Split split;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		split = TestDb.useSplitAccounts(registry);
	}

	private SingleConnectionDataSource source;

	private JdbcTemplate jdbc;

	private String out;

	private String err;

	@BeforeEach
	void 관리자로_붙는다() throws SQLException {
		this.source = new SingleConnectionDataSource(split.admin(), true);
		this.jdbc = new JdbcTemplate(this.source);
	}

	@AfterEach
	void 끊는다() {
		this.source.destroy();
	}

	@Test
	void 지울_표의_목록에는_프로젝트에_딸린_표가_하나도_빠지지_않는다() {
		TreeSet<String> attached = new TreeSet<>(this.jdbc.queryForList(
				"SELECT table_name FROM information_schema.columns WHERE table_schema = database() AND column_name = 'project'",
				String.class));
		attached.add("projects");
		// project 열이 없어도 딸린 표를 외래 키로 가리키면 딸린 표다(이력, 표시한 영역)
		int before;
		do {
			before = attached.size();
			for (Map<String, Object> key : this.jdbc.queryForList(
					"SELECT table_name AS child, referenced_table_name AS parent FROM information_schema.key_column_usage "
							+ "WHERE table_schema = database() AND referenced_table_name IS NOT NULL")) {
				if (attached.contains(key.get("parent"))) {
					attached.add((String) key.get("child"));
				}
			}
		}
		while (attached.size() > before);

		assertThat(ClosedProjectPurge.TABLES.keySet()).containsExactlyInAnyOrderElementsOf(attached);
	}

	@Test
	void 확인한_프로젝트만_딸린_줄까지_지우고_나머지는_그대로_둔다() {
		long now = System.currentTimeMillis();
		long user = user();
		fill("alive", user, null);
		fill("recent", user, now - 29 * DAY);
		fill("due-other", user, now - 40 * DAY);
		Map<String, List<Map<String, Object>>> before = everything();
		fill("due", user, now - 31 * DAY);
		Map<String, List<Map<String, Object>>> filled = everything();
		ClosedProjectPurge.TABLES.keySet()
			.forEach(table -> assertThat(filled.get(table).size()).as("시험이 채우지 않은 표: " + table)
				.isGreaterThan(before.get(table).size()));

		assertThat(run(migrate(), "owner", "--purge-closed")).as(this.err).isZero();
		assertThat(this.out).contains("due(due 프로젝트)", "due-other(", "items 2줄", "아무것도 지우지 않았다",
				"--project due --confirm due")
			.doesNotContain("alive", "recent");
		assertThat(run(migrate(), "owner", "--purge-closed", "--project", "due")).as(this.err).isZero();
		assertThat(this.out).contains("아무것도 지우지 않았다").doesNotContain("due-other");
		for (String kept : List.of("alive", "recent", "nowhere")) {
			assertThat(run(migrate(), "owner", "--purge-closed", "--project", kept, "--confirm", kept)).isEqualTo(2);
			assertThat(this.err).contains("아무것도 바꾸지 않았다.");
		}
		assertThat(run(server(), "owner", "--purge-closed", "--project", "due", "--confirm", "due")).isEqualTo(1);
		assertThat(this.err).contains("command denied");
		assertThat(everything()).isEqualTo(filled);

		assertThat(run(migrate(), "owner", "--purge-closed", "--project", "due", "--confirm", "due")).as(this.err)
			.isZero();
		assertThat(this.out).contains("프로젝트 due(due 프로젝트)와 딸린 것을 모두 지웠다");
		assertThat(everything()).isEqualTo(before);
	}

	@Test
	void 확인_인자가_다르거나_다른_옵션과_섞으면_거절한다() {
		for (List<String> wrong : List.of(List.of("--purge-closed", "--confirm", "gone"),
				List.of("--purge-closed", "--project", "gone", "--confirm", "gon"),
				List.of("--purge-closed", "--project", "gone", "--confirm"),
				List.of("--purge-closed", "--project", "gone", "--email", "kim@garlic.test"),
				List.of("--project", "gone", "--email", "kim@garlic.test", "--confirm", "gone"))) {
			String[] args = new String[wrong.size() + 1];
			args[0] = "owner";
			System.arraycopy(wrong.toArray(), 0, args, 1, wrong.size());
			assertThat(run(migrate(), args)).as(wrong.toString()).isEqualTo(2);
			assertThat(this.err).contains("쓰는 법:");
		}
	}

	private Map<String, String> server() {
		return Map.of("GARLIC_DB_URL", split.adminUrl(), "GARLIC_DB_USER", split.appUser(), "GARLIC_DB_PASSWORD",
				split.appPassword());
	}

	/** compose.yaml이 넘기는 것과 같은 이름들이다. */
	private Map<String, String> migrate() {
		Map<String, String> env = new HashMap<>(server());
		env.put("GARLIC_DB_MIGRATION_USER", split.migrateUser());
		env.put("GARLIC_DB_MIGRATION_PASSWORD", split.migratePassword());
		return env;
	}

	private int run(Map<String, String> env, String... args) {
		ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
		ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
		int code = OwnerCommand.run(args, env, new PrintStream(outBytes, true, StandardCharsets.UTF_8),
				new PrintStream(errBytes, true, StandardCharsets.UTF_8));
		this.out = outBytes.toString(StandardCharsets.UTF_8);
		this.err = errBytes.toString(StandardCharsets.UTF_8);
		return code;
	}

	/** 데이터베이스의 모든 표의 모든 줄. */
	private Map<String, List<Map<String, Object>>> everything() {
		Map<String, List<Map<String, Object>>> all = new TreeMap<>();
		for (String table : this.jdbc.queryForList(
				"SELECT table_name FROM information_schema.tables WHERE table_schema = database()", String.class)) {
			all.put(table, this.jdbc.queryForList("SELECT * FROM `" + table + "` ORDER BY 1, 2"));
		}
		return all;
	}

	private long user() {
		insert("INSERT INTO users(email, name, created_at, updated_at) VALUES ('kim@garlic.test', 'kim', 1, 1)");
		insert("INSERT INTO agent_clients(client_id, name, redirect_uris, source, created_at, last_used_at) "
				+ "VALUES ('client-aaaaaaaaaaaaaaaa', 'Claude', 'http://localhost/cb', 'test', 1, 1)");
		return this.jdbc.queryForObject("SELECT id FROM users WHERE email = 'kim@garlic.test'", Long.class);
	}

	/** 프로젝트를 만들고 딸린 표마다 줄을 넣는다. 서로 가리키는 열도 모두 채운다. */
	private void fill(String p, long user, Long closedAt) {
		TestDb.newProject(this.source, p, p + " 프로젝트");
		insert("INSERT INTO project_people(project, user_id, name, role, created_by, created_at, updated_by, updated_at) "
				+ "VALUES (?, ?, 'kim', 'owner', 'kim', 1, 'kim', 1)", p, user);
		insert("INSERT INTO members(project, name, kind, token_hash, created_by, created_at, user_id) "
				+ "VALUES (?, 'kim', 'member', ?, 'kim', 1, ?)", p, hash(), user);
		insert("INSERT INTO invites(project, email, role, token_hash, created_by_user, created_at, expires_at) "
				+ "VALUES (?, 'lee@garlic.test', 'member', ?, ?, 1, 2)", p, hash(), user);
		insert("INSERT INTO agent_logins(project, user_id, client_id, scope, access_hash, access_expires_at, refresh_hash, "
				+ "refresh_expires_at, created_at, ends_at) VALUES (?, ?, 'client-aaaaaaaaaaaaaaaa', 'mcp', ?, 2, ?, 2, 1, 2)", p,
				user, hash(), hash());
		long old = item(p, "옛 항목", "retired", null);
		long item = item(p, "새 항목", "valid", old);
		this.jdbc.update("UPDATE items SET replaced_by = ? WHERE id = ?", item, old);
		insert("INSERT INTO item_roles(item_id, project, role) VALUES (?, ?, 'backend')", item, p);
		insert("INSERT INTO item_history(item_id, `change`, changed_by, via, snapshot, changed_at) "
				+ "VALUES (?, 'create', 'kim', 'agent', '{}', 1)", item);
		long group = insert("INSERT INTO setting_groups(project, label, pick, created_by, created_at, updated_by, updated_at) "
				+ "VALUES (?, '묶음', 'one', 'kim', 1, 'kim', 1)", p);
		insert("INSERT INTO setting_options(item_id, project, mode, group_id, updated_by, updated_at) "
				+ "VALUES (?, ?, 'optional', ?, 'kim', 1)", item, p, group);
		insert("INSERT INTO setting_picks(item_id, project, person, picked, updated_via, updated_at) "
				+ "VALUES (?, ?, 'kim', 1, 'human', 1)", item, p);
		insert("INSERT INTO setting_watches(item_id, project, owner, repo, pinned, outcome) "
				+ "VALUES (?, ?, 'team', 'repo', 'v1', 'pending')", item, p);
		insert("INSERT INTO setting_recommendations(item_id, project, role, person, tool, owner, repo, path, commit_sha, "
				+ "stars, pushed_at, license, created_at) VALUES (?, ?, 'backend', 'kim', 'claude', 'team', 'repo', "
				+ "'a/SKILL.md', REPEAT('a', 40), 1, 1, 'MIT', 1)", item, p);
		insert("INSERT INTO skill_searches(project, role, person, words, searched_at) VALUES (?, 'backend', 'kim', 'mysql', 1)",
				p);
		long task = insert("INSERT INTO tasks(project, title, role, status, assignee, taken_at, created_by, created_via, "
				+ "created_at, updated_by, updated_at) VALUES (?, '할 일', 'backend', 'taken', 'kim', 1, 'kim', 'human', 1, 'kim', 1)",
				p);
		insert("INSERT INTO task_history(task_id, `change`, changed_by, snapshot, changed_at) VALUES (?, 'create', 'kim', '{}', 1)",
				task);
		long log = insert("INSERT INTO work_logs(project, author, agent_role, summary, changed, task_id, created_at) "
				+ "VALUES (?, 'kim', 'backend', '요약', '바꾼 것', ?, 1)", p, task);
		insert("INSERT INTO work_log_items(log_id, item_id, project) VALUES (?, ?, ?)", log, item, p);
		long claim = insert("INSERT INTO work_claims(project, author, agent_role, branch, summary, task_id, status, created_at, "
				+ "expires_at, released_at, released_by, release_reason, log_id) "
				+ "VALUES (?, 'kim', 'backend', 'feat/a', '요약', ?, 'released', 1, 2, 2, 'kim', 'done', ?)", p, task, log);
		insert("INSERT INTO work_claim_areas(claim_id, path) VALUES (?, 'src')", claim);
		if (closedAt != null) {
			this.jdbc.update("UPDATE projects SET closed_by = 'kim', closed_at = ? WHERE `key` = ?", closedAt, p);
		}
	}

	private long item(String project, String title, String status, Long replaces) {
		return insert("INSERT INTO items(project, title, kind, status, summary, author, via, created_at, updated_at, "
				+ "updated_by, updated_via, replaces) VALUES (?, ?, 'term', ?, '요약', 'kim', 'agent', 1, 1, 'kim', 'agent', ?)",
				project, title, status, replaces);
	}

	private long insert(String sql, Object... args) {
		this.jdbc.update(sql, args);
		return this.jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
	}

	private static String hash() {
		return Tokens.hash(Tokens.random());
	}

}
