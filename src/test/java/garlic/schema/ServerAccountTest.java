package garlic.schema;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import garlic.McpTestClient.ToolResult;
import garlic.McpTestClient;
import garlic.TestDb;
import garlic.TestItems;
import garlic.login.controller.Browser;
import garlic.project.service.OwnerCommand;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = "garlic.login.fake=true")
class ServerAccountTest {

	private static final Pattern INVITE = Pattern.compile("/invite/[A-Za-z0-9_-]{43}");

	private static TestDb.Split split;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		split = TestDb.useSplitAccounts(registry);
	}

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private DataSource dataSource;

	@Autowired
	private JdbcTemplate jdbc;

	private final JsonMapper json = JsonMapper.builder().build();

	@Test
	void 변경_파일은_따로_준_계정이_적용하고_서버는_읽기와_쓰기만_하는_계정으로_붙는다() throws Exception {
		assertThat(this.jdbc.queryForObject("SELECT current_user()", String.class)).isEqualTo(split.appUser() + "@%");
		assertThat(this.jdbc.queryForObject("SELECT current_role()", String.class)).isEqualTo("`garlic_app_role`@`%`");
		try (Connection admin = split.admin(); Statement statement = admin.createStatement();
				ResultSet rs = statement.executeQuery("SELECT count(*), sum(version IS NULL) FROM `" + split.database()
						+ "`.flyway_schema_history WHERE success = 1")) {
			rs.next();
			assertThat(rs.getLong(1)).isEqualTo(40);
			assertThat(rs.getLong(2)).isEqualTo(1);
		}
		List<String> grants = this.jdbc.queryForList("SHOW GRANTS FOR CURRENT_USER() USING 'garlic_app_role'", String.class)
			.stream()
			.filter(grant -> !grant.contains("`garlic_test_") || grant.contains("`" + split.database() + "`"))
			.toList();
		String all = String.join("\n", grants);
		assertThat(all).doesNotContain("ON `" + split.database() + "`.*")
			.doesNotContain("TRIGGER")
			.doesNotContain("DROP")
			.doesNotContain("ALTER")
			.doesNotContain("CREATE")
			.doesNotContain("ALL PRIVILEGES")
			.doesNotContain("flyway_schema_history")
			.doesNotContain("google_sub");
		assertThat(grants.stream().filter(grant -> grant.contains("DELETE")))
			.hasSize(2)
			.anySatisfy(grant -> assertThat(grant).contains("`item_roles`"))
			.anySatisfy(grant -> assertThat(grant)
				.startsWith("GRANT SELECT, INSERT, DELETE ON `" + split.database() + "`.`user_google_accounts` TO "));
		for (String history : List.of("item_history", "task_history", "project_history", "skill_searches",
				"setting_recommendations")) {
			assertThat(grants).anySatisfy(grant -> assertThat(grant)
				.startsWith("GRANT SELECT, INSERT ON `" + split.database() + "`.`" + history + "` TO "));
		}
		try (Connection admin = split.admin(); Statement statement = admin.createStatement();
				ResultSet rs = statement.executeQuery("SELECT count(*) FROM information_schema.triggers "
						+ "WHERE trigger_schema = '" + split.database() + "'")) {
			rs.next();
			assertThat(rs.getLong(1)).isZero();
		}
	}

	@Test
	void 서버_계정은_트리거와_테이블을_지우거나_만들거나_고치지_못한다() throws Exception {
		List<String> denied = List.of("CREATE TRIGGER t_extra BEFORE UPDATE ON items FOR EACH ROW SET NEW.title = NEW.title",
				"ALTER TABLE items ADD COLUMN extra INT", "ALTER TABLE items DROP CHECK items_chk_1",
				"DROP TABLE item_history", "TRUNCATE TABLE item_history", "CREATE TABLE extra (id INT PRIMARY KEY)",
				"CREATE INDEX idx_extra ON items(title)", "DROP DATABASE `" + split.database() + "`",
				"SET GLOBAL log_bin_trust_function_creators = 0", "CREATE USER 'ghost'@'%' IDENTIFIED BY RANDOM PASSWORD",
				"SELECT * FROM flyway_schema_history", "DELETE FROM flyway_schema_history",
				"GRANT DELETE ON items TO 'garlic_app_role'");
		List<String> wentThrough = new ArrayList<>();
		try (Connection connection = this.dataSource.getConnection(); Statement statement = connection.createStatement()) {
			for (String sql : denied) {
				try {
					statement.execute(sql);
					wentThrough.add(sql);
				}
				catch (SQLException e) {
					assertThat(e.getErrorCode()).as(sql + ": " + e.getMessage()).isIn(1142, 1044, 1227);
				}
			}
		}
		assertThat(wentThrough).isEmpty();
		try (Connection admin = split.admin(); Statement statement = admin.createStatement();
				ResultSet rs = statement.executeQuery("SELECT (SELECT count(*) FROM information_schema.triggers "
						+ "WHERE trigger_schema = database()), (SELECT count(*) FROM information_schema.tables "
						+ "WHERE table_schema = database())")) {
			rs.next();
			assertThat(rs.getLong(1)).isZero();
			assertThat(rs.getLong(2)).isEqualTo(29);
		}
	}

	@Test
	void 서버_계정은_기록을_지우거나_바뀌면_안_되는_열을_고치지_못한다() throws Exception {
		if (this.jdbc.queryForObject("SELECT count(*) FROM projects WHERE `key` = 'rules'", Long.class) == 0) {
			TestDb.newProject(this.dataSource, "rules", "규칙 프로젝트");
		}
		long now = System.currentTimeMillis();
		this.jdbc.update("INSERT INTO items(project,title,kind,status,summary,author,via,created_at,updated_at,"
				+ "updated_by,updated_via) VALUES ('rules',?,'term','valid','요약','kim','agent',?,?,'kim','agent')",
				"용어 " + now, now, now);
		long item = this.jdbc.queryForObject("SELECT max(id) FROM items WHERE project = 'rules'", Long.class);

		assertThat(errorCode("DELETE FROM items WHERE id = " + item)).isEqualTo(1142);
		assertThat(errorCode("DELETE FROM item_history WHERE item_id = " + item)).isEqualTo(1142);
		assertThat(errorCode("UPDATE item_history SET changed_by = 'x' WHERE item_id = " + item)).isEqualTo(1142);
		assertThat(errorCode("DELETE FROM projects WHERE `key` = 'rules'")).isEqualTo(1142);
		assertThat(errorCode("DELETE FROM login_sessions")).isEqualTo(1142);
		assertThat(errorCode("DELETE FROM setting_picks")).isEqualTo(1142);
		assertThat(errorCode("DELETE FROM setting_options")).isEqualTo(1142);
		assertThat(errorCode("UPDATE setting_picks SET person = 'lee'")).isEqualTo(1143);
		assertThat(errorCode("UPDATE items SET author = 'lee' WHERE id = " + item)).isEqualTo(1143);
		assertThat(errorCode("UPDATE members SET token_hash = REPEAT('a', 64) WHERE project = 'rules'")).isEqualTo(1143);
		assertThat(errorCode("UPDATE invites SET token_hash = REPEAT('a', 64) WHERE project = 'rules'")).isEqualTo(1143);
		assertThat(errorCode("UPDATE invites SET email = NULL WHERE project = 'rules'")).isNull();
		assertThat(errorCode("UPDATE user_google_accounts SET google_sub = 'test-sub-moved'")).isEqualTo(1142);
		assertThat(errorCode("UPDATE users SET google_sub = 'test-sub-moved'")).isEqualTo(1054);
		assertThat(errorCode("UPDATE tasks SET title = 'x' WHERE project = 'rules'")).isEqualTo(1143);
		assertThat(errorCode("UPDATE tasks SET body = 'x' WHERE project = 'rules'")).isEqualTo(1143);
		assertThat(errorCode("UPDATE tasks SET role = 'x' WHERE project = 'rules'")).isEqualTo(1143);
		assertThat(errorCode("UPDATE work_claims SET summary = 'x' WHERE project = 'rules'")).isEqualTo(1143);
		assertThat(errorCode("UPDATE work_claims SET agent_role = 'x' WHERE project = 'rules'")).isEqualTo(1143);
		assertThat(errorCode("UPDATE work_claims SET tool = 'x' WHERE project = 'rules'")).isEqualTo(1143);
		assertThat(errorCode("UPDATE items SET summary = '고친 요약', updated_at = updated_at + 1, updated_by = 'lee', "
				+ "updated_via = 'human' WHERE id = " + item)).isNull();
		assertThat(errorCode("INSERT INTO item_history(item_id, `change`, changed_by, via, snapshot, changed_at) "
				+ "VALUES (" + item + ", 'edit', 'lee', 'human', '{}', 1)")).isNull();
	}

	@Test
	void 서버_계정만으로_프로젝트를_만들고_발급하고_제안하고_승인하고_표시를_등록한다() throws Exception {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ByteArrayOutputStream err = new ByteArrayOutputStream();
		int code;
		try (Connection connection = this.dataSource.getConnection()) {
			code = OwnerCommand.run(
					new String[] { "owner", "--project", "split", "--label", "계정을 나눈 프로젝트", "--email", "boss@garlic.test" },
					connection, Clock.systemUTC(), new PrintStream(out, true, StandardCharsets.UTF_8),
					new PrintStream(err, true, StandardCharsets.UTF_8));
		}
		assertThat(code).as(err.toString(StandardCharsets.UTF_8)).isZero();
		Matcher matcher = INVITE.matcher(out.toString(StandardCharsets.UTF_8));
		assertThat(matcher.find()).isTrue();

		Browser boss = new Browser(this.port);
		assertThat(boss.get(matcher.group()).statusCode()).isEqualTo(303);
		assertThat(boss.login("boss@garlic.test", "boss", true, "/invite").statusCode()).isEqualTo(302);
		ok(boss.post("/api/invite/accept", null));
		String member = ok(boss.post("/api/projects/split/agent-tokens", Map.of("label", "시험 노트북"))).get("token")
			.asString();

		McpTestClient mcp = new McpTestClient(this.port);
		String session = mcp.openSession("split", member);
		Map<String, Object> proposal = TestItems.item("목록은 한 번에 20건을 준다", "decision", "목록 API의 기본 건수.", "backend");
		proposal.put("reason", "화면 한 장에 들어가는 건수다. 50건은 느려서 버렸다.");
		long item = TestItems.added(mcp.callTool("split", member, session, "add_item", proposal));
		assertThat(mcp.callTool("split", member, session, "brief", Map.of("role", "backend")).isError()).isFalse();

		JsonNode project = ok(boss.get("/api/projects/split"));
		JsonNode paths = ok(boss.patch("/api/projects/split", Map.of("label", project.get("label").asString(), "roles",
				project.get("roles"), "kinds", project.get("kinds"), "updatedAt", project.get("updatedAt").asLong(), "repos",
				List.of("github.com/team/split"), "partPaths", List.of(Map.of("path", "web/", "role", "frontend")))));
		assertThat(paths.get("repos").get(0).asString()).isEqualTo("github.com/team/split");
		assertThat(mcp.callTool("split", member, session, "brief", Map.of()).text()).contains("web/ → frontend");

		long readAt = this.jdbc.queryForObject("SELECT updated_at FROM items WHERE id = ?", Long.class, item);
		JsonNode edited = ok(boss.patch("/api/projects/split/items/" + item, Map.of("title", "목록은 한 번에 20건을 준다",
				"summary", "목록 API의 기본 건수.", "roles", List.of("frontend", "qa"), "updatedAt", readAt)));
		JsonNode approved = ok(boss.post("/api/projects/split/items/" + item + "/approve",
				Map.of("updatedAt", edited.get("updatedAt").asLong())));
		assertThat(approved.get("status").asString()).isEqualTo("valid");
		assertThat(this.jdbc.queryForList("SELECT role FROM item_roles WHERE item_id = ? ORDER BY role", String.class, item))
			.containsExactly("frontend", "qa");
		assertThat(this.jdbc.queryForList("SELECT `change` FROM item_history WHERE item_id = ? ORDER BY id",
				String.class, item))
			.containsExactly("create", "edit", "approve");

		ToolResult claimed = mcp.callTool("split", member, session, "claim_area", Map.of("agent_role", "backend", "branch",
				"feat/list", "areas", List.of("src/server/list"), "summary", "목록 API 만들기"));
		assertThat(claimed.isError()).as(claimed.text()).isFalse();
		ToolResult logged = mcp.callTool("split", member, session, "log_work", Map.of("agent_role", "backend", "summary",
				"목록 API 추가", "changed", "GET /list 를 만들었다.", "branch", "feat/list"));
		assertThat(logged.isError()).as(logged.text()).isFalse();
		assertThat(this.jdbc.queryForObject("SELECT status FROM work_claims WHERE project = 'split'", String.class))
			.isEqualTo("released");
	}

	private Integer errorCode(String sql) throws SQLException {
		try (Connection connection = this.dataSource.getConnection(); Statement statement = connection.createStatement()) {
			statement.execute(sql);
			return null;
		}
		catch (SQLException e) {
			return e.getErrorCode();
		}
	}

	private JsonNode ok(HttpResponse<String> response) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return this.json.readTree(response.body());
	}

}
