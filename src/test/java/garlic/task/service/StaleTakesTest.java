package garlic.task.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import javax.sql.DataSource;

import garlic.TestDb;
import garlic.TestItems;
import garlic.task.dto.TaskStaleDto;
import garlic.task.repository.TaskRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest
class StaleTakesTest {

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

	@BeforeEach
	void 프로젝트와_사람을_만든다() {
		TestItems.twoProjects(this.jdbc, this.dataSource);
		if (this.jdbc.queryForObject("SELECT count(*) FROM project_people WHERE project = 'game' AND name = 'kim'",
				Long.class) == 0) {
			long at = System.currentTimeMillis();
			if (this.jdbc.queryForObject("SELECT count(*) FROM users WHERE email = 'kim@garlic.test'", Long.class) == 0) {
				this.jdbc.update("INSERT INTO users(email,name,created_at,updated_at) VALUES ('kim@garlic.test','kim',?,?)", at, at);
			}
			long user = this.jdbc.queryForObject("SELECT id FROM users WHERE email = 'kim@garlic.test'", Long.class);
			this.jdbc.update("INSERT INTO project_people(project,user_id,name,role,created_by,created_at,updated_by,updated_at) "
					+ "VALUES ('game',?,'kim','owner','test',?,'test',?)", user, at, at);
		}
	}

	@Test
	void 시계가_25시간_지나면_신호_없는_맡은_일이_열림으로_돌아가고_이력에_만료로_남는다() {
		long start = System.currentTimeMillis();
		long task = this.tasks.insert("game", "만료 시험", "", "backend", null, null, "kim", "human", null, start);
		assertThat(this.tasks.take("game", task, "kim", null, start, start + 1)).isEqualTo(1);

		assertThat(at(start + 23 * HOUR).release()).extracting(TaskStaleDto::taskId).doesNotContain(task);
		assertThat(status(task)).isEqualTo("taken");

		assertThat(at(start + 25 * HOUR).release()).extracting(TaskStaleDto::taskId).contains(task);
		assertThat(this.jdbc.queryForMap("SELECT status, assignee, taken_at, updated_by FROM tasks WHERE id = ?", task))
			.containsEntry("status", "open")
			.containsEntry("assignee", null)
			.containsEntry("taken_at", null)
			.containsEntry("updated_by", StaleTakes.BY);
		assertThat(this.jdbc.queryForList("SELECT CONCAT(`change`, ':', changed_by) FROM task_history WHERE task_id = ? ORDER BY id",
				String.class, task))
			.containsExactly("create:kim", "take:kim", "release:만료");

		assertThat(at(start + 26 * HOUR).release()).extracting(TaskStaleDto::taskId).doesNotContain(task);
	}

	private StaleTakes at(long millis) {
		return new StaleTakes(this.tasks, Clock.fixed(Instant.ofEpochMilli(millis), ZoneOffset.UTC));
	}

	private String status(long task) {
		return this.jdbc.queryForObject("SELECT status FROM tasks WHERE id = ?", String.class, task);
	}

}
