package garlic.task.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import javax.sql.DataSource;

import garlic.TestDb;
import garlic.TestItems;
import garlic.claim.repository.ClaimRepository;
import garlic.task.dto.TaskStaleDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest
class StaleTakenTest {

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	private static final long HOUR = 3_600_000L;

	@Autowired
	private DataSource dataSource;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private TaskRepository tasks;

	@Autowired
	private ClaimRepository claims;

	private long now;

	private long cutoff;

	@BeforeEach
	void 프로젝트와_사람을_만든다() {
		TestItems.twoProjects(this.jdbc, this.dataSource);
		person("game", "kim");
		person("game", "lee");
		this.now = System.currentTimeMillis();
		this.cutoff = this.now - 24 * HOUR;
	}

	@Test
	void 가져간_뒤_24시간_넘게_신호가_없는_일만_고른다() {
		long silent = taken("kim", 30);
		long fresh = taken("kim", 2);
		long logged = taken("kim", 30);
		log(logged, null, "kim", this.now - HOUR);
		long oldLog = taken("kim", 30);
		log(oldLog, null, "kim", this.now - 26 * HOUR);
		long withPr = taken("kim", 30);
		log(withPr, "31", "kim", this.now - 29 * HOUR);
		long othersPr = taken("kim", 30);
		log(othersPr, "32", "lee", this.now - 29 * HOUR);
		long liveClaim = taken("kim", 30);
		this.claims.insert("game", "kim", "backend", null, "feat/a", "작업", liveClaim, this.now - 3 * HOUR, this.now + HOUR);
		long oldClaim = taken("kim", 30);
		this.claims.insert("game", "kim", "backend", null, "feat/b", "작업", oldClaim, this.now - 29 * HOUR, this.now - 25 * HOUR);
		long open = this.tasks.insert("game", "열린 일", "", "backend", null, null, "kim", "human", null, this.now - 30 * HOUR);

		List<Long> stale = this.tasks.staleTaken(this.cutoff).stream().map(TaskStaleDto::taskId).toList();

		assertThat(stale).contains(silent, oldLog, othersPr, oldClaim)
			.doesNotContain(fresh, logged, withPr, liveClaim, open);
		TaskStaleDto found = this.tasks.staleTaken(this.cutoff).stream().filter(t -> t.taskId() == silent).findFirst().orElseThrow();
		assertThat(found.project()).isEqualTo("game");
		assertThat(found.updatedAt())
			.isEqualTo(this.jdbc.queryForObject("SELECT updated_at FROM tasks WHERE id = ?", Long.class, silent));
	}

	private long taken(String assignee, int hoursAgo) {
		long at = this.now - hoursAgo * HOUR;
		long id = this.tasks.insert("game", "맡음 시험", "", "backend", null, null, "kim", "human", null, at - 1);
		assertThat(this.tasks.take("game", id, assignee, null, at - 1, at)).isEqualTo(1);
		return id;
	}

	private void log(long task, String pr, String author, long at) {
		this.jdbc.update("INSERT INTO work_logs(project,author,agent_role,summary,changed,pr,task_id,created_at) "
				+ "VALUES ('game',?,'backend','기록','바꾼 것',?,?,?)", author, pr, task, at);
	}

	private void person(String project, String name) {
		if (this.jdbc.queryForObject("SELECT count(*) FROM project_people WHERE project = ? AND name = ?", Long.class,
				project, name) > 0) {
			return;
		}
		long at = System.currentTimeMillis();
		String email = name + "@garlic.test";
		if (this.jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Long.class, email) == 0) {
			this.jdbc.update("INSERT INTO users(email,name,created_at,updated_at) VALUES (?,?,?,?)", email, name, at, at);
		}
		long user = this.jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
		this.jdbc.update("INSERT INTO project_people(project,user_id,name,role,created_by,created_at,updated_by,updated_at) "
				+ "VALUES (?,?,?,'member','test',?,'test',?)", project, user, name, at, at);
	}

}
