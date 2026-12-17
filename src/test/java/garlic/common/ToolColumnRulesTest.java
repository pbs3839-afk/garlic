package garlic.common;

import java.sql.SQLException;
import java.util.List;

import javax.sql.DataSource;

import garlic.TestDb;
import garlic.schema.SqlScript;
import garlic.task.repository.TaskRepository;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest
class ToolColumnRulesTest {

	private static final String USER = "INSERT INTO users(email,name,created_at,updated_at) VALUES (?,?,?,?)";

	private static final String SEAT = "INSERT INTO project_people(project,user_id,name,role,created_by,created_at,updated_by,updated_at) "
			+ "VALUES (?,?,?,?,'test',?,'test',?)";

	private static final String CLAIM = "INSERT INTO work_claims(project,author,agent_role,tool,branch,summary,created_at,expires_at) "
			+ "VALUES ('game','kim','backend',?,?,'도구 이름',?,?)";

	private static final String LOG = "INSERT INTO work_logs(project,author,agent_role,tool,summary,changed,created_at) "
			+ "VALUES ('game','kim','backend',?,'기록','바꾼 것',?)";

	private static final String TASK = "INSERT INTO tasks(project,title,body,role,status,created_by,created_via,created_tool,"
			+ "created_at,updated_by,updated_at) VALUES ('game',?,'','backend','open','kim',?,?,?,'kim',?)";

	private static final String TAKE = "UPDATE tasks SET status='taken', assignee=?, taken_at=?, taken_tool=?, updated_by=?, "
			+ "updated_at=? WHERE id=?";

	private static final String RELEASE = "UPDATE tasks SET status='open', assignee=NULL, taken_at=NULL, taken_tool=?, "
			+ "updated_by='kim', updated_at=? WHERE id=?";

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
	List<DynamicTest> 도구_이름의_규칙() throws SQLException {
		try (SqlScript script = new SqlScript(this.dataSource)) {
			this.s = script;
			this.s.newProject("game", "게임 프로젝트", "_template", "kim", this::tick);
			사람();
			작업_중_표시();
			작업_기록();
			할_일을_만든_도구();
			할_일을_가져간_도구();
			다시_만든_트리거의_기존_규칙();
			return this.s.tests(25);
		}
	}

	private void 사람() throws SQLException {
		this.s.execute(USER, "kim@garlic.test", "김", tick(), tick());
		this.s.execute(USER, "lee@garlic.test", "이", tick(), tick());
		this.s.execute(SEAT, "game", user("kim"), "kim", "owner", tick(), tick());
		this.s.execute(SEAT, "game", user("lee"), "lee", "member", tick(), tick());
	}

	private void 작업_중_표시() {
		long now = tick();
		this.s.pass("도구 이름을 적은 표시", CLAIM, "Codex", "feat/t1", now, now + HOUR);
		this.s.pass("도구 없이 건 표시(0021 전과 같음)", CLAIM, null, "feat/t2", now, now + HOUR);
		this.s.pass("40자 도구 이름", CLAIM, "가".repeat(40), "feat/t3", now, now + HOUR);
		this.s.reject("41자 도구 이름 거절", CLAIM, "가".repeat(41), "feat/t6", now, now + HOUR);
		this.s.check("표시에 남은 도구", this.s.value("SELECT tool FROM work_claims WHERE branch='feat/t1'"), "Codex");
	}

	private void 작업_기록() {
		this.s.pass("도구 이름을 적은 기록", LOG, "Claude", tick());
		this.s.pass("도구 없이 남긴 기록(0022 전과 같음)", LOG, null, tick());
		this.s.reject("41자 도구 이름 기록 거절", LOG, "a".repeat(41), tick());
		this.s.reject("기록의 도구 바꾸기 거절", "UPDATE work_logs SET tool='Gemini' WHERE tool='Claude'");
	}

	private void 할_일을_만든_도구() {
		long at = tick();
		this.s.pass("에이전트가 만든 일에 도구", TASK, "에이전트 일", "agent", "Codex", at, at);
		at = tick();
		this.s.pass("사람이 만든 일은 도구 없음", TASK, "사람 일", "human", null, at, at);
		at = tick();
		this.s.pass("도구를 모르는 에이전트 일(0023 전과 같음)", TASK, "옛 에이전트 일", "agent", null, at, at);
		this.s.reject("만든 도구 바꾸기 거절", "UPDATE tasks SET created_tool='Gemini', updated_at=? WHERE id=?", tick(),
				task("에이전트 일"));
		this.s.reject("만든 도구 지우기 거절", "UPDATE tasks SET created_tool=NULL, updated_at=? WHERE id=?", tick(),
				task("에이전트 일"));
	}

	private void 할_일을_가져간_도구() {
		long agentTask = task("에이전트 일");
		long humanTask = task("사람 일");
		this.s.pass("에이전트가 도구와 같이 가져가기", TAKE, "lee", tick(), "Claude", "lee", tick(), agentTask);
		this.s.pass("사람이 화면에서 가져가기(도구 없음)", TAKE, "kim", tick(), null, "kim", tick(), humanTask);
		this.s.reject("제목 고치기 거절(서버 계정에 권한 없음)", "UPDATE tasks SET title='에이전트 일 다듬기', updated_by='lee', "
				+ "updated_at=? WHERE id=?", tick(), agentTask);
		this.s.pass("내려놓으면 도구도 비움", RELEASE, null, tick(), agentTask);
		this.s.pass("다시 다른 도구로 가져가기", TAKE, "kim", tick(), "Gemini", "kim", tick(), agentTask);
		this.s.check("가져간 도구", this.s.value("SELECT taken_tool FROM tasks WHERE id=?", agentTask), "Gemini");
	}

	private void 다시_만든_트리거의_기존_규칙() {
		long agentTask = task("에이전트 일");
		this.s.reject("만든 경로 바꾸기 거절", "UPDATE tasks SET created_via='human', created_tool=NULL, updated_at=? WHERE id=?",
				tick(), agentTask);
		this.s.reject("만든 시각 바꾸기 거절", "UPDATE tasks SET created_at=created_at-1, updated_at=? WHERE id=?", tick(), agentTask);
		this.s.reject("만든 사람 바꾸기 거절", "UPDATE tasks SET created_by='lee', updated_at=? WHERE id=?", tick(), agentTask);
		this.s.reject("할 일 삭제 거절", "DELETE FROM tasks WHERE id=?", agentTask);
		long at = tick();
		this.s.pass("끝내기", "UPDATE tasks SET status='done', closed_by='kim', closed_at=?, updated_by='kim', updated_at=? "
				+ "WHERE id=?", at, at, agentTask);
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
