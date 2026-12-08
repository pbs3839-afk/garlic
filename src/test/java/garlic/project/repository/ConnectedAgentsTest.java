package garlic.project.repository;

import static org.assertj.core.api.Assertions.assertThat;

import garlic.TestDb;
import garlic.agentlogin.repository.AgentLoginRepository;
import garlic.auth.Tokens;
import garlic.member.repository.MemberRepository;
import garlic.project.service.ProjectService;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(properties = "garlic.tokens=")
class ConnectedAgentsTest {

	private static final long HOUR = 3_600_000L;

	private static final long NOW = 240 * HOUR;

	private static final long SINCE = NOW - ProjectService.RECENT;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private ProjectRepository projects;

	@Autowired
	private MemberRepository members;

	@Autowired
	private AgentLoginRepository logins;

	private void newProject(String key) {
		this.jdbc.update(ProjectSql.INSERT_PROJECT, key, key + " 프로젝트", 1000L);
		this.jdbc.update(ProjectSql.COPY_ROLES, key, "lead", 1000L, "_template");
		this.jdbc.update(ProjectSql.COPY_KINDS, key, "lead", 1000L, "_template");
	}

	private void claim(String project, String author, String role, String branch, long at, boolean released) {
		this.jdbc.update("INSERT INTO work_claims(project, author, agent_role, branch, summary, created_at, expires_at, status, "
				+ "released_at, released_by, release_reason) VALUES (?, ?, ?, ?, '작업', ?, ?, ?, ?, ?, ?)", project, author, role,
				branch, at, at + 4 * HOUR, released ? "released" : "active", released ? at + 1 : null,
				released ? author : null, released ? "done" : null);
	}

	private long agentToken(String project, String name) {
		this.jdbc.update("INSERT INTO members(project,name,kind,token_hash,created_by,created_at) VALUES (?,?,'member',?,'test',1000)",
				project, name, Tokens.hash("test-token-" + name));
		return this.jdbc.queryForObject("SELECT id FROM members WHERE project = ? AND name = ?", Long.class, project, name);
	}

	private long seat(String project, String name) {
		this.jdbc.update("INSERT INTO users(email,name,created_at,updated_at) VALUES (?,?,1000,1000)",
				project + "-" + name + "@garlic.test", name);
		long user = this.jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, project + "-" + name + "@garlic.test");
		this.jdbc.update("INSERT INTO project_people(project,user_id,name,role,created_by,created_at,updated_by,updated_at) "
				+ "VALUES (?,?,?,'member','test',1000,'test',1000)", project, user, name);
		return user;
	}

	private void client(String clientId) {
		this.jdbc.update("INSERT INTO agent_clients(client_id,name,redirect_uris,source,created_at,last_used_at) "
				+ "VALUES (?,'Claude Code','http://127.0.0.1/cb','127.0.0.1',1000,1000)", clientId);
	}

	private long login(String project, long user, String clientId, String name, long at) {
		this.jdbc.update("INSERT INTO agent_logins(project,user_id,client_id,scope,access_hash,access_expires_at,refresh_hash,"
				+ "refresh_expires_at,created_at,ends_at) VALUES (?,?,?,'mcp',?,?,?,?,?,?)", project, user, clientId,
				Tokens.hash("test-access-" + project + name), at + HOUR, Tokens.hash("test-refresh-" + project + name),
				at + 10 * HOUR, at, at + 20 * HOUR);
		return this.jdbc.queryForObject("SELECT id FROM agent_logins WHERE access_hash = ?", Long.class,
				Tokens.hash("test-access-" + project + name));
	}

	private void log(String project, String author, String role, String branch, long at) {
		this.jdbc.update("INSERT INTO work_logs(project, author, agent_role, summary, changed, branch, created_at) "
				+ "VALUES (?, ?, ?, '한 일', '바꾼 것', ?, ?)", project, author, role, branch, at);
	}

	@Test
	void 에이전트는_최근_24시간의_사람_파트_브랜치_조합으로_센다() {
		newProject("cnt1");
		newProject("cnt1b");
		claim("cnt1", "kim", "backend", "feat/a", NOW - HOUR, false);
		log("cnt1", "kim", "backend", "feat/a", NOW - HOUR / 2);
		log("cnt1", "kim", "frontend", "feat/a", NOW - HOUR / 2);
		claim("cnt1", "lee", "backend", "feat/b", NOW - 2 * HOUR, true);
		log("cnt1", "lee", "backend", null, NOW - HOUR);
		claim("cnt1", "park", "backend", "feat/c", NOW - 25 * HOUR, true);
		log("cnt1", "park", "backend", "feat/c", SINCE - 1);
		log("cnt1b", "choi", "backend", "feat/d", NOW - HOUR);

		assertThat(this.projects.agentsSince("cnt1", SINCE)).isEqualTo(4);
		assertThat(this.projects.agentsSince("cnt1b", SINCE)).isEqualTo(1);
	}

	@Test
	void 표시도_기록도_없으면_에이전트는_0이다() {
		newProject("cnt2");
		assertThat(this.projects.agentsSince("cnt2", SINCE)).isZero();
	}

	@Test
	void 컴퓨터는_최근_24시간_안에_쓴_살아_있는_토큰으로_센다() {
		newProject("cnt3");
		long recent = agentToken("cnt3", "kim");
		long old = agentToken("cnt3", "lee");
		agentToken("cnt3", "park");
		long revoked = agentToken("cnt3", "choi");
		this.members.touch(recent, NOW - HOUR);
		this.members.touch(old, NOW - 25 * HOUR);
		this.members.touch(revoked, NOW - HOUR);
		this.members.revoke("cnt3", revoked, "test", NOW);

		assertThat(this.members.usedTokensSince("cnt3", SINCE)).isEqualTo(1);
		assertThat(this.projects.connectedAgents("cnt3", NOW)).isEqualTo(2);
	}

	@Test
	void 붙인_에이전트는_한_번이라도_쓴_토큰과_로그인을_같이_센다() {
		newProject("cnt4");
		newProject("cnt5");
		client("test-client-connected-00001");
		long token = agentToken("cnt4", "kim");
		agentToken("cnt4", "lee");
		this.members.touch(token, NOW - HOUR);
		long park = seat("cnt4", "park");
		long used = login("cnt4", park, "test-client-connected-00001", "used", NOW - 2 * HOUR);
		login("cnt4", park, "test-client-connected-00001", "unused", NOW - 2 * HOUR);
		long revoked = login("cnt4", park, "test-client-connected-00001", "revoked", NOW - 2 * HOUR);
		long ended = login("cnt4", park, "test-client-connected-00001", "ended", NOW - 30 * HOUR);
		long idle = login("cnt4", park, "test-client-connected-00001", "idle", NOW - 12 * HOUR);
		this.logins.touch(used, NOW - HOUR);
		this.logins.touch(revoked, NOW - HOUR);
		this.logins.revoke(revoked, "test", "person", NOW);
		this.logins.touch(ended, NOW - 29 * HOUR);
		this.logins.touch(idle, NOW - 11 * HOUR);
		long choi = seat("cnt5", "choi");
		this.logins.touch(login("cnt5", choi, "test-client-connected-00001", "only", NOW - 2 * HOUR), NOW - HOUR);

		assertThat(this.projects.connectedAgents("cnt4", NOW)).isEqualTo(2);
		assertThat(this.projects.connectedAgents("cnt5", NOW)).isEqualTo(1);
	}

}
