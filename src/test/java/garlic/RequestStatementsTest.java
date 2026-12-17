package garlic;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import javax.sql.DataSource;

import garlic.McpTestClient.ToolResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * 요청 하나가 MySQL에 보내는 문장 수를 MySQL의 일반 기록(general log)으로 센다. 부하 시험(docs/load-test.md)에서
 * 문장 수가 많아 CPU를 쓴 것이 보여서, 트랜잭션을 나누거나 읽기 전용을 켜고 끄는 문장이 다시 늘지 않게 지킨다.
 *
 * <p>일반 기록은 서버 전체에 켜지므로 시험이 한 번에 하나씩 돌 때만 정확하다. 그래서 상한은 넉넉하게 둔다.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = "garlic.tokens=kim:test-token-kim:game,lee:test-token-lee:game")
class RequestStatementsTest {

	private static final String KIM = "test-token-kim";

	private static final String LEE = "test-token-lee";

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

	private String kim;

	@BeforeEach
	void 프로젝트와_세션을_만든다() throws Exception {
		TestItems.twoProjects(this.jdbc, this.dataSource);
		this.mcp = new McpTestClient(this.port);
		this.kim = this.mcp.openSession("game", KIM);
	}

	@Test
	void 파일_수정_전_확인과_brief와_검색이_보내는_문장_수() throws Exception {
		ToolResult claimed = this.mcp.callTool("game", KIM, this.kim, "claim_area", Map.of("agent_role", "backend",
				"branch", "feat/count", "areas", List.of("count/server"), "summary", "문장 수 세기"));
		assertThat(claimed.isError()).as(claimed.text()).isFalse();
		// 남의 표시도 하나 둔다. 확인이 남의 영역을 보는 길도 센다.
		String lee = this.mcp.openSession("game", LEE);
		assertThat(this.mcp.callTool("game", LEE, lee, "claim_area", Map.of("agent_role", "backend", "branch",
				"feat/other", "areas", List.of("count/web"), "summary", "남의 작업")).isError()).isFalse();
		// 처음 부를 때만 하는 일(준비, 캐시)이 섞이지 않게 한 번씩 먼저 부른다.
		check("count/server/a.ts", "feat/count");
		this.mcp.callTool("game", KIM, this.kim, "brief", Map.of("role", "backend"));
		this.mcp.callTool("game", KIM, this.kim, "search_items", Map.of("query", "로그인"));

		List<String> free = statements(() -> check("count/free/a.ts", "feat/count"));
		List<String> taken = statements(() -> check("count/web/a.ts", "feat/count"));
		List<String> mine = statements(() -> check("count/server/b.ts", "feat/count"));
		// 내 표시의 만료를 늘리는 길. 만료를 앞당겨 두면 확인이 늘린다.
		this.jdbc.update("UPDATE work_claims SET expires_at = expires_at - 1800000 WHERE branch = 'feat/count'");
		List<String> extend = statements(() -> check("count/server/c.ts", "feat/count"));
		List<String> brief = statements(
				() -> this.mcp.callTool("game", KIM, this.kim, "brief", Map.of("role", "backend")).text());
		List<String> search = statements(
				() -> this.mcp.callTool("game", KIM, this.kim, "search_items", Map.of("query", "로그인")).text());

		report("claims/check free", free);
		report("claims/check taken", taken);
		report("claims/check mine", mine);
		report("claims/check mine+extend", extend);
		report("brief", brief);
		report("search_items", search);

		for (List<String> one : List.of(free, taken, mine, extend, brief, search)) {
			assertThat(one).as("읽기 전용을 켜고 끄는 문장은 DB에 보내지 않는다")
				.noneMatch(sql -> sql.toUpperCase().contains("SESSION TRANSACTION READ"));
		}
		for (List<String> one : List.of(free, taken, mine, extend, brief, search)) {
			assertThat(one.get(0)).as("토큰 확인은 트랜잭션 없이 문장 하나로 한다 %s", one).containsIgnoringCase("members");
		}
		assertThat(free.size()).as("free %s", free).isLessThanOrEqualTo(7);
		assertThat(taken.size()).as("taken %s", taken).isLessThanOrEqualTo(7);
		assertThat(mine.size()).as("mine %s", mine).isLessThanOrEqualTo(7);
		assertThat(extend.size()).as("extend %s", extend).isLessThanOrEqualTo(9);
		assertThat(search.size()).as("search %s", search).isLessThanOrEqualTo(7);
		assertThat(brief.size()).as("brief %s", brief).isLessThanOrEqualTo(35);
	}

	private String check(String path, String branch) throws Exception {
		HttpResponse<String> response = this.mcp.postTo("/p/game/claims/check", KIM,
				"{\"path\":\"" + path + "\",\"branch\":\"" + branch + "\"}");
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return response.body();
	}

	/** 일반 기록을 켜고 요청 하나를 보낸 뒤, 그동안 서버가 보낸 문장을 돌려준다. 이 연결이 보낸 것은 뺀다. */
	private static List<String> statements(Callable<String> request) throws Exception {
		try (Connection admin = TestDb.admin(); Statement statement = admin.createStatement()) {
			statement.execute("SET GLOBAL log_output = 'TABLE'");
			statement.execute("TRUNCATE TABLE mysql.general_log");
			statement.execute("SET GLOBAL general_log = 'ON'");
			try {
				request.call();
			}
			finally {
				statement.execute("SET GLOBAL general_log = 'OFF'");
			}
			List<String> sent = new ArrayList<>();
			try (ResultSet rows = statement.executeQuery("SELECT CONVERT(argument USING utf8mb4) FROM mysql.general_log "
					+ "WHERE command_type IN ('Query', 'Execute') AND thread_id <> CONNECTION_ID() ORDER BY event_time")) {
				while (rows.next()) {
					sent.add(rows.getString(1));
				}
			}
			return sent;
		}
	}

	private static void report(String name, List<String> sent) {
		System.out.println("[문장 수] " + name + ": " + sent.size());
		for (String sql : sent) {
			System.out.println("    " + (sql.length() > 140 ? sql.substring(0, 140) + "..." : sql));
		}
	}

}
