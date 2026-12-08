package garlic.task.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Set;

import javax.sql.DataSource;

import garlic.TestDb;
import garlic.TestItems;
import garlic.task.repository.TaskRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest
class DoneOnDeployTest {

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	private static final String REPO = "pbs3839-afk/garlic";

	@Autowired
	private DataSource dataSource;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private DoneOnDeploy doneOnDeploy;

	@Autowired
	private TaskRepository tasks;

	@BeforeEach
	void 프로젝트와_사람을_만든다() {
		TestItems.twoProjects(this.jdbc, this.dataSource);
		person("game", "kim");
		person("demo", "kim");
	}

	@Test
	void 적힌_PR이_배포되면_맡은_일이_배포로_끝나고_이력에_남는다() {
		long task = task("game", "kim");
		log("game", task, "101");

		List<Long> done = this.doneOnDeploy.finish("game", REPO, Set.of(100L, 101L, 102L), Set.of());

		assertThat(done).containsExactly(task);
		assertThat(this.jdbc.queryForMap("SELECT status, closed_by, updated_by, assignee FROM tasks WHERE id = ?", task))
			.containsEntry("status", "done")
			.containsEntry("closed_by", "배포")
			.containsEntry("updated_by", "배포")
			.containsEntry("assignee", "kim");
		assertThat(this.jdbc.queryForList("SELECT `change` FROM task_history WHERE task_id = ? ORDER BY id", String.class, task))
			.containsExactly("create", "take", "done");
		assertThat(this.jdbc.queryForObject(
				"SELECT changed_by FROM task_history WHERE task_id = ? AND `change` = 'done'", String.class, task))
			.isEqualTo("배포");
	}

	@Test
	void 같은_판으로_다시_떠도_두_번_끝내지_않는다() {
		long task = task("game", "kim");
		log("game", task, "111");

		assertThat(this.doneOnDeploy.finish("game", REPO, Set.of(111L), Set.of())).containsExactly(task);
		long closedAt = this.jdbc.queryForObject("SELECT closed_at FROM tasks WHERE id = ?", Long.class, task);
		assertThat(this.doneOnDeploy.finish("game", REPO, Set.of(111L), Set.of())).isEmpty();

		assertThat(this.jdbc.queryForObject("SELECT closed_at FROM tasks WHERE id = ?", Long.class, task)).isEqualTo(closedAt);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM task_history WHERE task_id = ? AND `change` = 'done'",
				Long.class, task)).isOne();
	}

	@Test
	void 다른_프로젝트의_할_일은_끝나지_않는다() {
		long mine = task("game", "kim");
		long other = task("demo", "kim");
		log("game", mine, "121");
		log("demo", other, "121");

		assertThat(this.doneOnDeploy.finish("game", REPO, Set.of(121L), Set.of())).containsExactly(mine);

		assertThat(status(other)).isEqualTo("taken");
	}

	@Test
	void 끝났거나_취소한_일과_열린_일은_그대로_둔다() {
		long done = task("game", "kim");
		long dropped = task("game", "kim");
		long open = task("game", null);
		log("game", done, "131");
		log("game", dropped, "131");
		log("game", open, "131");
		close(done, "done", "kim");
		close(dropped, "dropped", "kim");

		assertThat(this.doneOnDeploy.finish("game", REPO, Set.of(131L), Set.of())).isEmpty();

		assertThat(this.jdbc.queryForMap("SELECT status, closed_by FROM tasks WHERE id = ?", done))
			.containsEntry("status", "done").containsEntry("closed_by", "kim");
		assertThat(this.jdbc.queryForMap("SELECT status, closed_by FROM tasks WHERE id = ?", dropped))
			.containsEntry("status", "dropped").containsEntry("closed_by", "kim");
		assertThat(status(open)).isEqualTo("open");
	}

	@Test
	void 목록에_없는_PR이나_PR_없는_기록만_붙은_일은_끝나지_않는다() {
		long notDeployed = task("game", "kim");
		long noPr = task("game", "kim");
		long noNumber = task("game", "kim");
		log("game", notDeployed, "142");
		log("game", noPr, null);
		log("game", noNumber, "아직 없음");
		log("game", null, "141");

		assertThat(this.doneOnDeploy.finish("game", REPO, Set.of(141L), Set.of())).isEmpty();

		assertThat(List.of(status(notDeployed), status(noPr), status(noNumber))).containsOnly("taken");
	}

	@Test
	void 담당자가_아닌_사람의_기록에_적힌_PR로는_끝나지_않는다() {
		long task = task("game", "kim");
		log("game", task, "191", "lee");

		assertThat(this.doneOnDeploy.finish("game", REPO, Set.of(191L), Set.of())).isEmpty();
		assertThat(status(task)).isEqualTo("taken");

		log("game", task, "192");
		assertThat(this.doneOnDeploy.finish("game", REPO, Set.of(192L), Set.of())).containsExactly(task);
	}

	@Test
	void 다른_저장소의_PR_주소로는_끝나지_않는다() {
		long task = task("game", "kim");
		log("game", task, "https://github.com/someone/other/pull/195");

		assertThat(this.doneOnDeploy.finish("game", REPO, Set.of(195L), Set.of())).isEmpty();
		assertThat(status(task)).isEqualTo("taken");
	}

	@Test
	void 적힌_PR이_여럿이면_모두_배포된_뒤에_끝난다() {
		long task = task("game", "kim");
		log("game", task, "151");
		log("game", task, "152");

		assertThat(this.doneOnDeploy.finish("game", REPO, Set.of(151L), Set.of())).isEmpty();
		assertThat(status(task)).isEqualTo("taken");

		assertThat(this.doneOnDeploy.finish("game", REPO, Set.of(151L, 152L), Set.of())).containsExactly(task);
		assertThat(status(task)).isEqualTo("done");
	}

	@Test
	void 머지하지_않고_닫은_PR은_빼고_나머지가_모두_배포되면_끝난다() {
		long task = task("game", "kim");
		log("game", task, "201");
		log("game", task, "202");

		assertThat(this.doneOnDeploy.finish("game", REPO, Set.of(), Set.of(201L))).isEmpty();
		assertThat(this.doneOnDeploy.finish("game", REPO, Set.of(202L), Set.of(201L))).containsExactly(task);
	}

	@Test
	void 배포된_PR이_닫은_목록에도_있으면_배포된_것으로_본다() {
		long task = task("game", "kim");
		log("game", task, "221");

		assertThat(this.doneOnDeploy.finish("game", REPO, Set.of(221L), Set.of(221L))).containsExactly(task);
	}

	@Test
	void 닫은_PR만_적힌_일은_끝나지_않는다() {
		long task = task("game", "kim");
		log("game", task, "211");

		assertThat(this.doneOnDeploy.finish("game", REPO, Set.of(212L), Set.of(211L))).isEmpty();
		assertThat(status(task)).isEqualTo("taken");
	}

	@Test
	void PR_칸의_여러_모양을_읽는다() {
		long url = task("game", "kim");
		long hash = task("game", "kim");
		long two = task("game", "kim");
		log("game", url, "https://github.com/pbs3839-afk/garlic/pull/161");
		log("game", hash, "#162");
		log("game", two, "PR 163, 164");

		assertThat(this.doneOnDeploy.finish("game", REPO, Set.of(161L, 162L, 163L), Set.of())).containsExactlyInAnyOrder(url, hash);
		assertThat(status(two)).isEqualTo("taken");
		assertThat(this.doneOnDeploy.finish("game", REPO, Set.of(161L, 162L, 163L, 164L), Set.of())).containsExactly(two);
	}

	@Test
	void 읽은_뒤_사람이_바꾼_일은_배포가_덮어쓰지_않는다() {
		long task = task("game", "kim");
		long readAt = this.jdbc.queryForObject("SELECT updated_at FROM tasks WHERE id = ?", Long.class, task);
		close(task, "done", "kim");

		assertThat(this.tasks.closeByDeploy("game", task, DoneOnDeploy.BY, readAt, System.currentTimeMillis())).isZero();
		assertThat(this.jdbc.queryForObject("SELECT closed_by FROM tasks WHERE id = ?", String.class, task)).isEqualTo("kim");
	}

	@Test
	void 서버가_뜰_때_배포_묶음의_파일을_읽어_끝낸다(@TempDir Path dir) throws Exception {
		long task = task("game", "kim");
		long other = task("game", "kim");
		log("game", task, "171");
		log("game", other, "172");
		log("game", task, "173");
		Path file = dir.resolve("release.properties");
		Files.writeString(file, "# 시험\nproject=game\ncommit=test-commit\nprs=170,171\nclosed=173\n", StandardCharsets.UTF_8);

		new DoneOnDeploy(this.tasks, Clock.systemUTC(), file.toString()).run(null);

		assertThat(status(task)).isEqualTo("done");
		assertThat(status(other)).isEqualTo("taken");
	}

	@Test
	void 파일이_없거나_잘못돼도_서버는_뜨고_아무것도_끝내지_않는다(@TempDir Path dir) throws Exception {
		long task = task("game", "kim");
		log("game", task, "181");
		Path bad = dir.resolve("bad.properties");
		Files.writeString(bad, "project=game\nprs=181,abc\n", StandardCharsets.UTF_8);
		Path noProject = dir.resolve("no-project.properties");
		Files.writeString(noProject, "prs=181\n", StandardCharsets.UTF_8);

		new DoneOnDeploy(this.tasks, Clock.systemUTC(), dir.resolve("missing.properties").toString()).run(null);
		new DoneOnDeploy(this.tasks, Clock.systemUTC(), bad.toString()).run(null);
		new DoneOnDeploy(this.tasks, Clock.systemUTC(), noProject.toString()).run(null);
		new DoneOnDeploy(this.tasks, Clock.systemUTC(), "").run(null);

		assertThat(status(task)).isEqualTo("taken");
	}

	@Test
	void 배포_묶음_파일을_읽는다(@TempDir Path dir) throws Exception {
		Path file = dir.resolve("release.properties");
		Files.writeString(file, "project=garlic\ncommit=abc\nprs=3,1, 2\n", StandardCharsets.UTF_8);
		assertThat(DeployedRelease.read(file)).contains(new DeployedRelease("garlic", "", "abc", Set.of(1L, 2L, 3L), Set.of()));
		Files.writeString(file, "project=garlic\nrepo=pbs3839-afk/garlic\ncommit=abc\nprs=1\n", StandardCharsets.UTF_8);
		assertThat(DeployedRelease.read(file)).contains(new DeployedRelease("garlic", REPO, "abc", Set.of(1L), Set.of()));

		Files.writeString(file, "project=garlic\nprs=\n", StandardCharsets.UTF_8);
		assertThat(DeployedRelease.read(file)).contains(new DeployedRelease("garlic", "", "", Set.of(), Set.of()));

		Files.writeString(file, "project=garlic\nprs=1\nclosed=95,87\n", StandardCharsets.UTF_8);
		assertThat(DeployedRelease.read(file)).contains(new DeployedRelease("garlic", "", "", Set.of(1L), Set.of(87L, 95L)));
		Files.writeString(file, "project=garlic\nprs=1\nclosed=x\n", StandardCharsets.UTF_8);
		assertThatThrownBy(() -> DeployedRelease.read(file)).isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("closed");

		assertThat(DeployedRelease.read(dir.resolve("none"))).isEmpty();
		Files.writeString(file, "project=garlic\nprs=1,#2\n", StandardCharsets.UTF_8);
		assertThatThrownBy(() -> DeployedRelease.read(file)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void PR_번호를_꺼낸다() {
		assertThat(PrNumbers.of("51", REPO)).containsExactly(51L);
		assertThat(PrNumbers.of("#51", REPO)).containsExactly(51L);
		assertThat(PrNumbers.of("PR 50, 51", REPO)).containsExactly(50L, 51L);
		assertThat(PrNumbers.of("https://github.com/pbs3839-afk/garlic/pull/51", REPO)).containsExactly(51L);
		assertThat(PrNumbers.of("https://github.com/pbs3839-afk/garlic/pull/51/files", REPO)).containsExactly(51L);
		assertThat(PrNumbers.of("PR 51(feat/web-2)", REPO)).containsExactly(51L);
		assertThat(PrNumbers.of("없음", REPO)).isEmpty();
		assertThat(PrNumbers.of("https://example.test/issues/7", REPO)).isEmpty();
		assertThat(PrNumbers.of(null, REPO)).isEmpty();
		assertThat(PrNumbers.of(" ", REPO)).isEmpty();
		assertThat(PrNumbers.of("https://github.com/someone/other/pull/51", REPO)).isEmpty();
		assertThat(PrNumbers.of("https://github.com/PBS3839-AFK/Garlic/pull/51", REPO)).containsExactly(51L);
		assertThat(PrNumbers.of("https://github.com/pbs3839-afk/garlic/pull/51", "")).isEmpty();
	}

	private void person(String project, String name) {
		if (this.jdbc.queryForObject("SELECT count(*) FROM project_people WHERE project = ? AND name = ?", Long.class,
				project, name) > 0) {
			return;
		}
		long now = System.currentTimeMillis();
		String email = name + "@garlic.test";
		if (this.jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Long.class, email) == 0) {
			this.jdbc.update("INSERT INTO users(email,name,created_at,updated_at) VALUES (?,?,?,?)", email, name, now, now);
		}
		long user = this.jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
		this.jdbc.update("INSERT INTO project_people(project,user_id,name,role,created_by,created_at,updated_by,updated_at) "
				+ "VALUES (?,?,?,'owner','test',?,'test',?)", project, user, name, now, now);
	}

	private long task(String project, String assignee) {
		long now = System.currentTimeMillis();
		long id = this.tasks.insert(project, "배포 시험", "", "backend", null, null, "kim", "human", null, now);
		if (assignee != null) {
			assertThat(this.tasks.take(project, id, assignee, null, now, now + 1)).isEqualTo(1);
		}
		return id;
	}

	private void log(String project, Long task, String pr) {
		log(project, task, pr, "kim");
	}

	private void log(String project, Long task, String pr, String author) {
		this.jdbc.update("INSERT INTO work_logs(project,author,agent_role,summary,changed,pr,task_id,created_at) "
				+ "VALUES (?,?,'backend','기록','바꾼 것',?,?,?)", project, author, pr, task, System.currentTimeMillis());
	}

	private void close(long task, String status, String by) {
		long at = this.jdbc.queryForObject("SELECT updated_at FROM tasks WHERE id = ?", Long.class, task) + 1;
		this.jdbc.update("UPDATE tasks SET status=?, closed_by=?, closed_at=?, updated_by=?, updated_at=? WHERE id=?", status,
				by, at, by, at, task);
	}

	private String status(long task) {
		return this.jdbc.queryForObject("SELECT status FROM tasks WHERE id = ?", String.class, task);
	}

}
