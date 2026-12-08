package garlic.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import garlic.McpTestClient;
import garlic.McpTestClient.ToolResult;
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
		properties = { "garlic.tokens=kim:test-token-kim:game|demo", "garlic.limits.items-per-day=2",
				"garlic.limits.logs-per-day=2", "garlic.limits.claims-per-day=2", "garlic.limits.tasks-per-day=2" })
class DailyLimitsToolTest {

	private static final String KIM = "test-token-kim";

	private static final String LIMIT = "거절: 이 프로젝트에서 최근 24시간의 ";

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
	void 프로젝트와_주인을_만든다() throws Exception {
		TestItems.twoProjects(this.jdbc, this.dataSource);
		if (this.jdbc.queryForObject("SELECT count(*) FROM project_people WHERE name = 'kim'", Long.class) == 0) {
			long now = System.currentTimeMillis();
			this.jdbc.update("INSERT INTO users(email,name,created_at,updated_at) VALUES ('kim@garlic.test','kim',?,?)", now,
					now);
			long user = this.jdbc.queryForObject("SELECT id FROM users WHERE email = 'kim@garlic.test'", Long.class);
			this.jdbc.update("UPDATE members SET user_id = ? WHERE name = 'kim' AND user_id IS NULL", user);
			for (String project : List.of("game", "demo")) {
				this.jdbc.update("INSERT INTO project_people(project,user_id,name,role,created_by,created_at,updated_by,updated_at) "
						+ "VALUES (?,?,'kim','owner','test',?,'test',?)", project, user, now, now);
			}
		}
		this.mcp = new McpTestClient(this.port);
	}

	@Test
	void 항목은_프로젝트마다_하루_한도까지만_넣고_다른_프로젝트는_따로_센다() throws Exception {
		String game = this.mcp.openSession("game", KIM);
		TestItems.added(item(game, "game", "첫째"));
		TestItems.added(item(game, "game", "둘째"));
		assertThat(item(game, "game", "셋째").text()).startsWith(LIMIT + "항목 수가 하루 한도(2개)에 닿았다.");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM items WHERE project = 'game'", Long.class)).isEqualTo(2);

		String demo = this.mcp.openSession("demo", KIM);
		TestItems.added(item(demo, "demo", "다른 프로젝트"));

		this.jdbc.update("UPDATE items SET created_at = created_at - ?, updated_at = updated_at - ? WHERE project = 'game'",
				DailyLimits.DAY, DailyLimits.DAY);
		TestItems.added(item(game, "game", "하루 지난 뒤"));
	}

	@Test
	void 작업_기록과_작업_중_표시와_할_일도_하루_한도에서_멈춘다() throws Exception {
		String game = this.mcp.openSession("game", KIM);
		for (int i = 0; i < 2; i++) {
			assertThat(log(game, i).isError()).isFalse();
			assertThat(claim(game, "feat/limit-" + i).isError()).isFalse();
			assertThat(task(game, "할 일 " + i).isError()).isFalse();
		}
		assertThat(log(game, 2).text()).startsWith(LIMIT + "작업 기록 수가 하루 한도(2개)에 닿았다.");
		assertThat(claim(game, "feat/limit-2").text()).startsWith(LIMIT + "작업 중 표시 수가 하루 한도(2개)에 닿았다.");
		assertThat(task(game, "할 일 2").text()).startsWith(LIMIT + "할 일 수가 하루 한도(2개)에 닿았다.");
		assertThat(claim(game, "feat/limit-0").isError()).as("이미 있는 내 표시를 늘리는 것은 새로 만드는 것이 아니다").isFalse();
	}

	private ToolResult item(String session, String project, String title) throws Exception {
		return this.mcp.callTool(project, KIM, session, "add_item", TestItems.item(title, "term", "한도 시험", "common"));
	}

	private ToolResult log(String session, int n) throws Exception {
		return this.mcp.callTool("game", KIM, session, "log_work",
				Map.of("agent_role", "backend", "summary", "한도 시험 " + n, "changed", "없음"));
	}

	private ToolResult claim(String session, String branch) throws Exception {
		Map<String, Object> arguments = new HashMap<>();
		arguments.put("agent_role", "backend");
		arguments.put("branch", branch);
		arguments.put("summary", "한도 시험");
		arguments.put("areas", List.of("limit/" + branch.replace('/', '-') + "/a"));
		return this.mcp.callTool("game", KIM, session, "claim_area", arguments);
	}

	private ToolResult task(String session, String title) throws Exception {
		return this.mcp.callTool("game", KIM, session, "create_task",
				Map.of("agent_role", "planning", "title", title, "role", "backend"));
	}

}
