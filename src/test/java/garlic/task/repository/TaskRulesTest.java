package garlic.task.repository;

import java.sql.SQLException;
import java.util.List;

import javax.sql.DataSource;

import garlic.TestDb;
import garlic.schema.SqlScript;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest
class TaskRulesTest {

	private static final String USER = "INSERT INTO users(email,name,created_at,updated_at) VALUES (?,?,?,?)";

	private static final String SEAT = "INSERT INTO project_people(project,user_id,name,role,created_by,created_at,updated_by,updated_at) "
			+ "VALUES (?,?,?,?,'test',?,'test',?)";

	private static final String TASK = "INSERT INTO tasks(project,title,body,role,due_on,status,created_by,created_via,created_at,"
			+ "updated_by,updated_at) VALUES (?,?,?,?,?,?,?,?,?,?,?)";

	private static final String TAKE = "UPDATE tasks SET status='taken', assignee=?, taken_at=?, updated_by=?, updated_at=? WHERE id=?";

	private static final String RELEASE = "UPDATE tasks SET status='open', assignee=NULL, taken_at=NULL, updated_by=?, updated_at=? "
			+ "WHERE id=?";

	private static final String CLAIM = "INSERT INTO work_claims(project,author,agent_role,branch,summary,task_id,created_at,expires_at) "
			+ "VALUES (?,?,?,?,?,?,?,?)";

	private static final String LOG = "INSERT INTO work_logs(project,author,agent_role,summary,changed,task_id,created_at) "
			+ "VALUES (?,?,'backend','기록','바꾼 것',?,?)";

	private static final long HOUR = 3600 * 1000L;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.useSplitAccounts(registry);
	}

	@Autowired
	private DataSource dataSource;

	private SqlScript s;

	private long t = System.currentTimeMillis();

	@TestFactory
	List<DynamicTest> 할_일의_규칙() throws SQLException {
		try (SqlScript script = new SqlScript(this.dataSource)) {
			this.s = script;
			this.s.newProject("game", "게임 프로젝트", "_template", "kim", this::tick);
			this.s.newProject("other", "다른 프로젝트", "_template", "kim", this::tick);
			사람();
			만들기();
			가져가기와_내려놓기();
			끝내기와_취소();
			이력();
			작업_중_표시에_잇기();
			작업_기록에_잇기();
			return this.s.tests(28);
		}
	}

	private void 사람() throws SQLException {
		this.s.execute(USER, "kim@garlic.test", "김", tick(), tick());
		this.s.execute(USER, "lee@garlic.test", "이", tick(), tick());
		this.s.execute(USER, "han@garlic.test", "한", tick(), tick());
		this.s.execute(SEAT, "game", user("kim"), "kim", "owner", tick(), tick());
		this.s.execute(SEAT, "game", user("lee"), "lee", "member", tick(), tick());
		this.s.execute(SEAT, "game", user("han"), "han", "member", tick(), tick());
		this.s.execute("UPDATE project_people SET status='left' WHERE project='game' AND name='han'");
		this.s.execute(SEAT, "other", user("lee"), "lee", "member", tick(), tick());
	}

	private void 만들기() {
		long at = tick();
		this.s.pass("할 일 만들기", TASK, "game", "로그인 화면", "구글 로그인 단추", "frontend", "2026-12-01", "open", "kim", "human", at, "kim", at);
		at = tick();
		this.s.pass("파트와 마감 없이 만들기", TASK, "game", "배포 문서", "", null, null, "open", "lee", "human", at, "lee", at);
		at = tick();
		this.s.reject("없는 파트 거절", TASK, "game", "파트", "", "lead", null, "open", "kim", "human", at, "kim", at);
		this.s.reject("없는 경로 거절", TASK, "game", "경로", "", null, null, "open", "kim", "mail", at, "kim", at);
		this.s.reject("없는 상태 거절", "UPDATE tasks SET status='doing' WHERE id=?", task("로그인 화면"));
		this.s.reject("할 일 삭제 거절", "DELETE FROM tasks WHERE id=?", task("로그인 화면"));
	}

	private void 가져가기와_내려놓기() {
		long login = task("로그인 화면");
		this.s.reject("담당자 없이 맡음 거절", "UPDATE tasks SET status='taken', updated_by='lee', updated_at=? WHERE id=?", tick(), login);
		this.s.reject("열린 일에 담당자 거절", "UPDATE tasks SET assignee='lee', taken_at=?, updated_by='lee', updated_at=? WHERE id=?",
				tick(), tick(), login);
		this.s.reject("프로젝트에 없는 사람이 가져가기 거절", TAKE, "park", tick(), "park", tick(), login);
		this.s.pass("가져가기", TAKE, "lee", tick(), "lee", tick(), login);
		this.s.reject("만든 사람 바꾸기 거절", "UPDATE tasks SET created_by='lee' WHERE id=?", login);
		this.s.pass("내려놓기", RELEASE, "lee", tick(), login);
		this.s.pass("다른 사람이 가져가기", TAKE, "kim", tick(), "kim", tick(), login);
		this.s.reject("제목 고치기 거절(서버 계정에 권한 없음)",
				"UPDATE tasks SET title='로그인 화면 다듬기', updated_by='kim', updated_at=? WHERE id=?", tick(), login);
		this.s.pass("맡은 채로 시작일과 마감 고치기",
				"UPDATE tasks SET start_on='2026-12-08', due_on='2026-12-12', updated_by='kim', updated_at=? WHERE id=?", tick(), login);
	}

	private void 끝내기와_취소() {
		long login = task("로그인 화면");
		long deploy = task("배포 문서");
		this.s.reject("끝낸 사람 없이 끝내기 거절", "UPDATE tasks SET status='done', updated_by='kim', updated_at=? WHERE id=?", tick(), login);
		long at = tick();
		this.s.pass("끝내기", "UPDATE tasks SET status='done', closed_by='kim', closed_at=?, updated_by='kim', updated_at=? WHERE id=?",
				at, at, login);
		at = tick();
		this.s.pass("열린 일 취소", "UPDATE tasks SET status='dropped', closed_by='lee', closed_at=?, updated_by='lee', updated_at=? "
				+ "WHERE id=?", at, at, deploy);
	}

	private void 이력() {
		long login = task("로그인 화면");
		this.s.pass("이력 한 줄 넣기", "INSERT INTO task_history(task_id, `change`, changed_by, snapshot, changed_at) "
				+ "VALUES (?, 'done', 'kim', '{}', ?)", login, tick());
		this.s.reject("이력 고치기 거절", "UPDATE task_history SET changed_by='x' WHERE task_id=?", login);
		this.s.reject("이력 삭제 거절", "DELETE FROM task_history WHERE task_id=?", login);
	}

	private void 작업_중_표시에_잇기() throws SQLException {
		long at = tick();
		this.s.execute(TASK, "game", "검색", "", "backend", null, "open", "kim", "human", at, "kim", at);
		long search = task("검색");
		at = tick();
		this.s.execute(TASK, "other", "다른 일", "", null, null, "open", "lee", "human", at, "lee", at);
		long other = task("다른 일");
		this.s.execute(TAKE, "lee", tick(), "lee", tick(), search);
		long now = tick();
		this.s.reject("다른 프로젝트의 할 일에 표시 거절", CLAIM, "game", "lee", "backend", "feat/x", "x", other, now, now + HOUR);
		this.s.pass("내가 맡은 일에 표시", CLAIM, "game", "lee", "backend", "feat/search", "검색", search, now, now + HOUR);
		this.s.pass("할 일 없이 표시(지금과 같음)", CLAIM, "game", "kim", "backend", "feat/z", "z", null, now, now + HOUR);
		this.s.pass("표시를 연장해도 할 일은 그대로", "UPDATE work_claims SET expires_at=expires_at+1 WHERE branch='feat/search'");
	}

	private void 작업_기록에_잇기() {
		long search = task("검색");
		this.s.pass("기록을 할 일에 붙이기", LOG, "game", "lee", search, tick());
		this.s.pass("끝낸 일에도 기록", LOG, "game", "kim", task("로그인 화면"), tick());
		this.s.reject("다른 프로젝트의 할 일에 기록 거절", LOG, "game", "lee", task("다른 일"), tick());
	}

	private long user(String name) {
		return this.s.number("SELECT id FROM users WHERE email=?", name + "@garlic.test");
	}

	private long task(String title) {
		return this.s.number("SELECT id FROM tasks WHERE title=? ORDER BY id LIMIT 1", title);
	}

	private long tick() {
		return ++this.t;
	}

}
