package garlic.agentlogin.repository;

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
class AgentLoginRulesTest {

	private static final String USER = "INSERT INTO users(email,name,created_at,updated_at) VALUES (?,?,?,?)";

	private static final String SEAT = "INSERT INTO project_people(project,user_id,name,role,created_by,created_at,updated_by,updated_at) "
			+ "VALUES (?,?,?,?,'test',?,'test',?)";

	private static final String CLIENT = "INSERT INTO agent_clients(client_id,name,redirect_uris,source,created_at,last_used_at) "
			+ "VALUES (?,?,?,'127.0.0.1',?,?)";

	private static final String LOGIN = "INSERT INTO agent_logins(project,user_id,client_id,scope,access_hash,access_expires_at,"
			+ "refresh_hash,refresh_expires_at,created_at,ends_at) VALUES (?,?,?,?,?,?,?,?,?,?)";

	private static final long HOUR = 3600 * 1000L;

	private static final long DAY = 24 * HOUR;

	private static final String CLAUDE = "test-client-claude-0000001";

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.useSplitAccounts(registry);
	}

	@Autowired
	private DataSource dataSource;

	private SqlScript s;

	private long t = System.currentTimeMillis();

	private long kim;

	private long lee;

	@TestFactory
	List<DynamicTest> 로그인으로_붙는_에이전트의_규칙() throws SQLException {
		try (SqlScript script = new SqlScript(this.dataSource)) {
			this.s = script;
			this.s.newProject("agents", "로그인 시험", "_template", "lead", this::tick);
			사람();
			등록();
			연결();
			토큰_바꾸기();
			끊기();
			return this.s.tests(28);
		}
	}

	private void 사람() throws SQLException {
		this.s.execute(USER, "agent-kim@garlic.test", "김", tick(), tick());
		this.kim = this.s.number("SELECT id FROM users WHERE email=?", "agent-kim@garlic.test");
		this.s.execute(USER, "agent-lee@garlic.test", "이", tick(), tick());
		this.lee = this.s.number("SELECT id FROM users WHERE email=?", "agent-lee@garlic.test");
		this.s.execute(SEAT, "agents", this.kim, "kim", "owner", tick(), tick());
	}

	private void 등록() {
		long now = tick();
		this.s.pass("이 컴퓨터로 돌아오는 프로그램 등록", CLIENT, CLAUDE, "Claude Code",
				"http://localhost:53682/callback", now, now);
		this.s.pass("돌아갈 주소 여럿(127.0.0.1, [::1], 포트 없음)", CLIENT, "test-client-codex-00000001", "Codex",
				"http://127.0.0.1/callback\nhttp://[::1]:8080/oauth/callback\nhttp://localhost/cb", now, now);
		this.s.reject("짧은 client_id 거절", CLIENT, "short", "Short", "http://localhost/cb", now, now);
		this.s.reject("같은 client_id 두 번 거절", CLIENT, CLAUDE, "Claude Code", "http://localhost/cb", now, now);
		this.s.reject("등록한 뒤 돌아갈 주소 바꾸기 거절",
				"UPDATE agent_clients SET redirect_uris='http://localhost/other' WHERE client_id=?", CLAUDE);
		this.s.reject("등록한 뒤 이름 바꾸기 거절", "UPDATE agent_clients SET name='Garlic 공식' WHERE client_id=?", CLAUDE);
		this.s.pass("마지막으로 쓴 때 앞으로", "UPDATE agent_clients SET last_used_at=? WHERE client_id=?", tick(), CLAUDE);
		this.s.reject("등록 지우기 거절", "DELETE FROM agent_clients WHERE client_id=?", CLAUDE);
	}

	private void 연결() {
		long now = tick();
		this.s.pass("자리가 있는 사람의 연결", LOGIN, "agents", this.kim, CLAUDE, "mcp", hash('a'), now + HOUR, hash('b'),
				now + 30 * DAY, now, now + 90 * DAY);
		this.s.pass("훅 전용 연결", LOGIN, "agents", this.kim, CLAUDE, "claims", hash('c'), now + HOUR, hash('d'),
				now + 30 * DAY, now, now + 90 * DAY);
		this.s.reject("등록하지 않은 프로그램 거절", LOGIN, "agents", this.kim, "test-client-unknown-000001", "mcp", hash('e'),
				now + HOUR, hash('f'), now + 30 * DAY, now, now + 90 * DAY);
		this.s.reject("없는 범위 거절", LOGIN, "agents", this.kim, CLAUDE, "admin", hash('e'), now + HOUR, hash('f'),
				now + 30 * DAY, now, now + 90 * DAY);
		this.s.reject("해시가 아닌 토큰 거절", LOGIN, "agents", this.kim, CLAUDE, "mcp", "garlic_t_plain", now + HOUR,
				hash('f'), now + 30 * DAY, now, now + 90 * DAY);
		this.s.reject("같은 접근 토큰 두 연결 거절", LOGIN, "agents", this.kim, CLAUDE, "mcp", hash('a'), now + HOUR, hash('f'),
				now + 30 * DAY, now, now + 90 * DAY);
		this.s.reject("접근 토큰과 갱신 토큰이 같으면 거절", LOGIN, "agents", this.kim, CLAUDE, "mcp", hash('e'), now + HOUR,
				hash('e'), now + 30 * DAY, now, now + 90 * DAY);
		this.s.check("살아 있는 연결 수", this.s.number("SELECT count(*) FROM agent_logins WHERE project='agents' AND live_user=?",
				this.kim), 2L);
	}

	private void 토큰_바꾸기() {
		long now = tick();
		this.s.pass("갱신하면 바로 전 갱신 토큰을 남긴다",
				"UPDATE agent_logins SET prev_refresh_hash=refresh_hash, rotated_at=?, access_hash=?, refresh_hash=?, "
						+ "access_expires_at=?, refresh_expires_at=?, last_used_at=? WHERE access_hash=?",
				now, hash('0'), hash('1'), now + HOUR, now + 30 * DAY, now, hash('a'));
		this.s.check("바로 전 갱신 토큰", this.s.column("SELECT prev_refresh_hash FROM agent_logins WHERE refresh_hash=?",
				hash('1')), List.of(hash('b')));
		this.s.reject("바로 전 값을 남기지 않고 갱신 토큰 바꾸기 거절",
				"UPDATE agent_logins SET refresh_hash=?, prev_refresh_hash=NULL WHERE refresh_hash=?", hash('2'), hash('1'));
		this.s.reject("연결의 사람 바꾸기 거절", "UPDATE agent_logins SET user_id=? WHERE refresh_hash=?", this.lee, hash('1'));
		this.s.reject("연결의 프로젝트 바꾸기 거절", "UPDATE agent_logins SET project='_template' WHERE refresh_hash=?",
				hash('1'));
		this.s.reject("범위 넓히기 거절", "UPDATE agent_logins SET scope='mcp' WHERE refresh_hash=?", hash('d'));
		this.s.reject("끝나는 때 늦추기 거절", "UPDATE agent_logins SET ends_at=ends_at+1 WHERE refresh_hash=?", hash('1'));
	}

	private void 끊기() {
		long now = tick();
		this.s.reject("이유 없이 끊기 거절", "UPDATE agent_logins SET revoked_at=?, revoked_by='kim' WHERE refresh_hash=?", now,
				hash('1'));
		this.s.reject("모르는 이유로 끊기 거절",
				"UPDATE agent_logins SET revoked_at=?, revoked_by='kim', revoke_reason='bored' WHERE refresh_hash=?", now,
				hash('1'));
		this.s.pass("사람이 끊기",
				"UPDATE agent_logins SET revoked_at=?, revoked_by='kim', revoke_reason='person' WHERE refresh_hash=?", now,
				hash('1'));
		this.s.reject("연결 지우기 거절", "DELETE FROM agent_logins WHERE refresh_hash=?", hash('d'));
		this.s.check("끊은 연결은 살아 있는 수에서 빠진다",
				this.s.number("SELECT count(*) FROM agent_logins WHERE project='agents' AND live_user=?", this.kim), 1L);
	}

	private static String hash(char letter) {
		return String.valueOf(letter).repeat(64);
	}

	private long tick() {
		return ++this.t;
	}

}
