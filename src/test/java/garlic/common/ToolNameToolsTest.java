package garlic.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import garlic.McpTestClient.ToolResult;
import garlic.McpTestClient;
import garlic.TestDb;
import garlic.TestItems;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = "garlic.tokens=kim:test-token-kim:game|demo,lee:test-token-lee:game")
class ToolNameToolsTest {

	private static final String KIM = "test-token-kim";

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private DataSource dataSource;

	@Autowired
	private JdbcTemplate jdbc;

	private McpTestClient mcp;

	@BeforeEach
	void 프로젝트와_사람을_만든다() {
		TestItems.twoProjects(this.jdbc, this.dataSource);
		person("kim", "owner");
		this.mcp = new McpTestClient(this.port);
	}

	@Test
	void 같은_토큰이라도_프로그램마다_도구_이름이_따로_남는다() throws Exception {
		String claude = this.mcp.openSessionAs("game", KIM, "claude-code");
		String codex = this.mcp.openSessionAs("game", KIM, "codex-mcp-client");
		String gemini = this.mcp.openSessionAs("game", KIM, "gemini-cli-mcp-client");

		ok(claim(claude, "feat/n1", "n1/server/a", Map.of()));
		ok(this.mcp.callTool("game", KIM, codex, "log_work",
				Map.of("agent_role", "frontend", "summary", "화면을 고쳤다", "changed", "web/src", "branch", "feat/n1-web")));
		ok(this.mcp.callTool("game", KIM, gemini, "create_task",
				Map.of("agent_role", "planning", "title", "도구 이름 시험 일", "role", "backend")));
		long task = this.jdbc.queryForObject("SELECT id FROM tasks WHERE title = '도구 이름 시험 일'", Long.class);
		ok(this.mcp.callTool("game", KIM, codex, "take_task", Map.of("agent_role", "backend", "task_id", task)));

		assertThat(this.jdbc.queryForMap("SELECT author, agent_role, tool FROM work_claims WHERE branch = 'feat/n1'"))
			.containsEntry("author", "kim").containsEntry("agent_role", "backend").containsEntry("tool", "Claude");
		assertThat(this.jdbc.queryForMap("SELECT author, agent_role, tool FROM work_logs WHERE branch = 'feat/n1-web'"))
			.containsEntry("author", "kim").containsEntry("agent_role", "frontend").containsEntry("tool", "Codex");
		assertThat(this.jdbc.queryForMap("SELECT created_by, created_via, created_tool, assignee, taken_tool FROM tasks "
				+ "WHERE id = ?", task))
			.containsEntry("created_by", "kim").containsEntry("created_via", "agent").containsEntry("created_tool", "Gemini")
			.containsEntry("assignee", "kim").containsEntry("taken_tool", "Codex");
	}

	@Test
	void 에이전트가_넘긴_입력값으로는_도구_이름을_정하지_못한다() throws Exception {
		String codex = this.mcp.openSessionAs("game", KIM, "codex-mcp-client");

		ToolResult claimed = claim(codex, "feat/n2", "n2/server/a", Map.of("tool", "Gemini", "client", "Gemini"));
		ToolResult logged = this.mcp.callTool("game", KIM, codex, "log_work", Map.of("agent_role", "backend", "summary",
				"입력값 시험", "changed", "없음", "branch", "feat/n2-log", "tool", "Gemini"));

		assertThat(this.jdbc.queryForList("SELECT tool FROM work_claims WHERE branch = 'feat/n2'", String.class))
			.containsExactly(claimed.isError() ? new String[0] : new String[] { "Codex" });
		assertThat(this.jdbc.queryForList("SELECT tool FROM work_logs WHERE branch = 'feat/n2-log'", String.class))
			.containsExactly(logged.isError() ? new String[0] : new String[] { "Codex" });
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM work_logs WHERE tool = 'Gemini'", Long.class)).isZero();
	}

	@Test
	void 모르는_이름은_다듬어_남기고_빈_이름은_알_수_없음이다() throws Exception {
		String odd = this.mcp.openSessionAs("game", KIM, "<b>my\u202E agent</b>\n" + "x".repeat(60));
		String empty = this.mcp.openSessionAs("game", KIM, "  ");

		ok(claim(odd, "feat/n3", "n3/server/a", Map.of()));
		ok(claim(empty, "feat/n4", "n4/server/a", Map.of()));

		String tool = this.jdbc.queryForObject("SELECT tool FROM work_claims WHERE branch = 'feat/n3'", String.class);
		assertThat(tool).startsWith("bmy agentb x").hasSize(30).doesNotContain("<", ">", "\u202E", "\n");
		assertThat(this.jdbc.queryForObject("SELECT tool FROM work_claims WHERE branch = 'feat/n4'", String.class))
			.isEqualTo("알 수 없음");
	}

	@Test
	void 같은_브랜치에_다른_프로그램이_영역을_더해도_처음_도구가_남는다() throws Exception {
		String claude = this.mcp.openSessionAs("game", KIM, "claude-code");
		String codex = this.mcp.openSessionAs("game", KIM, "codex-mcp-client");

		ok(claim(claude, "feat/n5", "n5/server/a", Map.of()));
		ok(claim(codex, "feat/n5", "n5/server/b", Map.of()));

		assertThat(this.jdbc.queryForList("SELECT tool FROM work_claims WHERE branch = 'feat/n5'", String.class))
			.containsExactly("Claude");
	}

	private ToolResult claim(String session, String branch, String area, Map<String, Object> extra) throws Exception {
		Map<String, Object> arguments = new HashMap<>(extra);
		arguments.put("agent_role", "backend");
		arguments.put("branch", branch);
		arguments.put("summary", "도구 이름 시험");
		arguments.put("areas", List.of(area));
		return this.mcp.callTool("game", KIM, session, "claim_area", arguments);
	}

	private static void ok(ToolResult result) {
		assertThat(result.isError()).as(result.text()).isFalse();
	}

	private void person(String name, String role) {
		if (this.jdbc.queryForObject("SELECT count(*) FROM project_people WHERE project = 'game' AND name = ?", Long.class,
				name) > 0) {
			return;
		}
		long now = System.currentTimeMillis();
		this.jdbc.update("INSERT INTO users(email,name,created_at,updated_at) VALUES (?,?,?,?)", name + "@garlic.test", name,
				now, now);
		long user = this.jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, name + "@garlic.test");
		this.jdbc.update("UPDATE members SET user_id = ? WHERE project = 'game' AND name = ? AND user_id IS NULL", user, name);
		this.jdbc.update("INSERT INTO project_people(project,user_id,name,role,created_by,created_at,updated_by,updated_at) "
				+ "VALUES ('game',?,?,?,'test',?,'test',?)", user, name, role, now, now);
	}

}
