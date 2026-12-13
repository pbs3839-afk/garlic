package garlic.item.tool;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import garlic.McpTestClient;
import garlic.McpTestClient.ToolResult;
import garlic.TestDb;
import garlic.TestItems;
import garlic.search.FakeSearchServer;
import garlic.search.FakeSearchServer.Answer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** 검색 서버를 켰을 때 search_items와 add_item의 비슷한 항목이 그 순서를 쓰고, 실패하면 낱말 검색으로 돌아가는지. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = { "garlic.tokens=kim:test-token-kim:game", "garlic.search.down-time=0s" })
class ItemSearchServerTest {

	private static final String KIM = "test-token-kim";

	private static final FakeSearchServer FAKE = new FakeSearchServer();

	@DynamicPropertySource
	static void settings(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
		registry.add("garlic.search.url", FAKE::url);
	}

	@AfterAll
	static void stop() {
		FAKE.close();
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
		FAKE.reset();
	}

	@Test
	void search_items는_검색_서버가_준_순서로_돌려주고_뜻으로_찾았다고_알린다() throws Exception {
		long friday = added("배포를 금요일에 하지 않는다", "금요일에는 배포하지 않는다.");
		long lunch = added("점심은 12시에 먹는다", "점심시간.");
		FAKE.reset();
		FAKE.answer = request -> Answer.ids(Long.toString(lunch), Long.toString(friday));

		ToolResult found = search(Map.of("query", "배포는"));

		assertThat(found.isError()).as(found.text()).isFalse();
		assertThat(found.text()).startsWith("2건. 낱말과 뜻이 가까운 것부터 준다.");
		assertThat(found.text().indexOf("#" + lunch)).isLessThan(found.text().indexOf("#" + friday));
		JsonNode request = FAKE.requests.get(0);
		assertThat(request.get("purpose").asString()).isEqualTo("search");
		assertThat(request.get("query").asString()).isEqualTo("배포는");
		assertThat(texts(request)).contains("배포를 금요일에 하지 않는다\n금요일에는 배포하지 않는다.\n본문");
	}

	@Test
	void search_items는_상태와_종류로_거른_항목만_검색_서버에_보낸다() throws Exception {
		long term = added("배포 용어", "배포라는 말.");
		Map<String, Object> decision = TestItems.item("배포는 하루 한 번", "decision", "하루 한 번.", "common");
		decision.put("reason", "시험 시간을 줄인다.");
		long review = TestItems.added(this.mcp.callTool("game", KIM, this.kim, "add_item", decision));
		FAKE.reset();

		search(Map.of("query", "배포", "kind", "term"));
		assertThat(ids(FAKE.requests.get(0))).contains(Long.toString(term)).doesNotContain(Long.toString(review));

		search(Map.of("query", "배포", "status", "review"));
		assertThat(ids(FAKE.requests.get(1))).contains(Long.toString(review)).doesNotContain(Long.toString(term));
	}

	@Test
	void search_items는_검색_서버가_실패하거나_맞는_것이_없다고_하면_낱말_검색을_쓴다() throws Exception {
		long monday = added("월요일오전에는 회의만 한다", "월요일 오전 회의.");

		FAKE.answer = request -> Answer.status(500);
		assertThat(search(Map.of("query", "월요일오전")).text()).startsWith("1건\n").contains("#" + monday);

		FAKE.answer = request -> Answer.ids();
		assertThat(search(Map.of("query", "월요일오전")).text()).startsWith("1건\n").contains("#" + monday);

		FAKE.answer = request -> Answer.ids("999999");
		assertThat(search(Map.of("query", "월요일오전")).text()).startsWith("1건\n").contains("#" + monday);
	}

	@Test
	void add_item은_낱말이_겹치지_않아도_검색_서버가_찾은_비슷한_유효_항목을_알려_준다() throws Exception {
		long first = added("릴리스는 주말에 금지", "주말 릴리스 없음.");
		FAKE.answer = request -> "similar".equals(request.get("purpose").asString()) ? Answer.ids(Long.toString(first))
				: Answer.ids();

		ToolResult second = this.mcp.callTool("game", KIM, this.kim, "add_item",
				TestItems.item("쉬는 날에는 출시하지 않는다", "term", "토요일과 일요일.", "common"));

		assertThat(second.text()).contains("비슷한 유효 항목이 있다").contains("#" + first + " | term | valid | 릴리스는 주말에 금지");
		JsonNode request = FAKE.requests.get(FAKE.requests.size() - 1);
		assertThat(request.get("query").asString()).isEqualTo("쉬는 날에는 출시하지 않는다\n토요일과 일요일.");
		assertThat(ids(request)).containsExactly(Long.toString(first));
	}

	@Test
	void add_item은_검색_서버가_실패하면_제목_낱말로_비슷한_항목을_찾는다() throws Exception {
		long first = added("점프는 2단까지 된다", "공중에서 한 번 더.");
		FAKE.answer = request -> Answer.status(503);

		ToolResult second = this.mcp.callTool("game", KIM, this.kim, "add_item",
				TestItems.item("점프는 벽에서도 된다", "term", "벽 점프.", "common"));

		assertThat(second.text()).contains("비슷한 유효 항목이 있다").contains("#" + first);
	}

	private long added(String title, String summary) throws Exception {
		Map<String, Object> item = TestItems.item(title, "term", summary, "common");
		item.put("body", "본문");
		return TestItems.added(this.mcp.callTool("game", KIM, this.kim, "add_item", item));
	}

	private ToolResult search(Map<String, Object> arguments) throws Exception {
		return this.mcp.callTool("game", KIM, this.kim, "search_items", arguments);
	}

	private static List<String> ids(JsonNode request) {
		List<String> ids = new ArrayList<>();
		request.get("documents").forEach(doc -> ids.add(doc.get("id").asString()));
		return ids;
	}

	private static List<String> texts(JsonNode request) {
		List<String> texts = new ArrayList<>();
		request.get("documents").forEach(doc -> texts.add(doc.get("text").asString()));
		return texts;
	}

}
