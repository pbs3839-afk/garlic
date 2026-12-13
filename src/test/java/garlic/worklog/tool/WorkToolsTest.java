package garlic.worklog.tool;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import garlic.McpTestClient.ToolResult;
import garlic.McpTestClient;
import garlic.TestDb;
import garlic.TestItems;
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

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = "garlic.tokens=kim:test-token-kim:game|demo,lee:test-token-lee:game")
class WorkToolsTest {

	private static final String KIM = "test-token-kim";

	private static final String LEE = "test-token-lee";

	private static final Pattern NEW_LOG = Pattern.compile("남긴 작업 기록: #(\\d+)");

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

	private String lee;

	private int serial;

	@BeforeEach
	void 프로젝트와_세션을_만든다() throws Exception {
		TestItems.twoProjects(this.jdbc, this.dataSource);
		this.mcp = new McpTestClient(this.port);
		this.kim = this.mcp.openSession("game", KIM);
		this.lee = this.mcp.openSession("game", LEE);
		this.serial = this.jdbc.queryForObject("SELECT count(*) FROM items", Integer.class);
	}

	@Test
	void 도구_목록에_두_도구가_나오고_폐기에는_되돌릴_수_없다는_표시가_붙는다() throws Exception {
		Map<String, JsonNode> tools = new HashMap<>();
		for (JsonNode tool : this.mcp.listTools("game", KIM, this.kim)) {
			tools.put(tool.get("name").asString(), tool);
		}

		assertThat(tools.get("retire_item").get("annotations").get("readOnlyHint").asBoolean()).isFalse();
		assertThat(tools.get("retire_item").get("annotations").get("destructiveHint").asBoolean()).isTrue();
		assertThat(tools.get("retire_item").get("inputSchema").get("properties").propertyNames())
			.containsExactlyInAnyOrder("id", "replaced_by");
		assertThat(tools.get("log_work").get("annotations").get("readOnlyHint").asBoolean()).isFalse();
		assertThat(tools.get("log_work").get("inputSchema").get("properties").propertyNames())
			.containsExactlyInAnyOrder("agent_role", "summary", "changed", "item_ids", "next_role", "handoff_note",
					"branch", "pr", "keep_claim", "task_id", "slipped_ids");
		assertThat(tools.get("log_work").get("inputSchema").get("required")).hasSize(3);
	}

	@Test
	void 내_주인이_만든_용어는_새_용어로_대신하고_폐기할_수_있다() throws Exception {
		long old = term(KIM, this.kim, "체력은 HP로 적는다");
		long next = term(KIM, this.kim, "체력은 hp로 적는다");

		ToolResult result = retire(KIM, this.kim, old, next);

		assertThat(result.isError()).as(result.text()).isFalse();
		assertThat(result.text()).isEqualTo("폐기한 항목: #" + old + ". 대신하는 항목: #" + next + ".");
		assertThat(this.jdbc.queryForMap("SELECT status, replaced_by, updated_by, updated_via FROM items WHERE id = ?",
				old))
			.containsEntry("status", "retired")
			.containsEntry("updated_by", "kim")
			.containsEntry("updated_via", "agent");
		assertThat(this.jdbc.queryForObject("SELECT replaced_by FROM items WHERE id = ?", Long.class, old))
			.isEqualTo(next);
		assertThat(this.jdbc.queryForList("SELECT `change` FROM item_history WHERE item_id = ? ORDER BY id",
				String.class, old))
			.containsExactly("create", "retire");
		assertThat(this.mcp.callTool("game", KIM, this.kim, "get_item", Map.of("id", old)).text())
			.contains("이 항목을 대신하는 항목: #" + next);
	}

	@Test
	void 승인이_필요한_종류는_폐기하지_못하고_대체_제안을_올리라고_알려_준다() throws Exception {
		Map<String, Object> rule = TestItems.item("PR은 한 명이 본다", "rule", "시험용 요약.", "common");
		long ruleId = TestItems.added(this.mcp.callTool("game", KIM, this.kim, "add_item", rule));
		TestItems.approve(this.jdbc, ruleId, "lead");
		long other = term(KIM, this.kim, "리뷰는 하루 안에 한다");

		ToolResult result = retire(KIM, this.kim, ruleId, other);

		assertThat(result.isError()).isTrue();
		assertThat(result.text()).startsWith("거절: 사람이 승인한 항목은 에이전트가 폐기하지 못한다(승인: lead).")
			.contains("add_item의 replaces");
		assertThat(this.jdbc.queryForObject("SELECT status FROM items WHERE id = ?", String.class, ruleId))
			.isEqualTo("valid");
	}

	@Test
	void 남이_만든_항목은_폐기하지_못한다() throws Exception {
		long kimsTerm = term(KIM, this.kim, "속도 단위는 m/s");
		long leesTerm = term(LEE, this.lee, "속도 단위는 km/h");

		ToolResult result = retire(LEE, this.lee, kimsTerm, leesTerm);

		assertThat(result.isError()).isTrue();
		assertThat(result.text()).contains("남이 만든 항목이다(만든 사람: kim)").contains("add_item의 replaces");
		assertThat(this.jdbc.queryForObject("SELECT status FROM items WHERE id = ?", String.class, kimsTerm))
			.isEqualTo("valid");
	}

	@Test
	void 대신하는_항목이_없거나_유효가_아니거나_자기_자신이면_거절한다() throws Exception {
		long old = term(KIM, this.kim, "쿠폰 코드는 대문자로 적는다");
		Map<String, Object> decision = TestItems.item("쿠폰은 주문당 한 장", "decision", "시험용 요약.", "common");
		decision.put("reason", "중복 사용을 막는다.");
		long onReview = TestItems.added(this.mcp.callTool("game", KIM, this.kim, "add_item", decision));

		assertThat(retire(KIM, this.kim, old, 999999).text()).contains("대신하는 항목이 이 프로젝트에 없다(#999999)");
		assertThat(retire(KIM, this.kim, old, onReview).text())
			.contains("대신하는 항목이 유효가 아니다(#" + onReview + ", review(검토 필요))");
		assertThat(retire(KIM, this.kim, old, old).text()).contains("폐기할 항목과 대신하는 항목이 같다");
		ToolResult missing = this.mcp.callTool("game", KIM, this.kim, "retire_item", Map.of("id", old));
		assertThat(missing.isError()).isTrue();
		assertThat(missing.text()).contains("retire_item").contains("replaced_by");
		assertThat(this.jdbc.queryForObject("SELECT status FROM items WHERE id = ?", String.class, old))
			.isEqualTo("valid");
	}

	@Test
	void 이미_폐기된_항목과_없는_번호와_다른_프로젝트의_항목은_거절한다() throws Exception {
		long old = term(KIM, this.kim, "시각은 KST로 저장한다");
		long next = term(KIM, this.kim, "시각은 UTC로 저장한다");
		long third = term(KIM, this.kim, "시각은 밀리초로 저장한다");
		retire(KIM, this.kim, old, next);

		ToolResult again = retire(KIM, this.kim, old, third);
		assertThat(again.isError()).isTrue();
		assertThat(again.text()).contains("이미 폐기된 항목이다(#" + old + ")").contains("그 항목을 대신하는 항목: #" + next);

		assertThat(retire(KIM, this.kim, 999999, next).text()).contains("이 프로젝트에 없는 항목 번호다(#999999)");

		String demo = this.mcp.openSession("demo", KIM);
		long inDemo = TestItems.added(this.mcp.callTool("demo", KIM, demo, "add_item", TestItems.item("데모의 용어", "term", "시험용 요약.", "common")));
		assertThat(retire(KIM, this.kim, inDemo, next).text()).contains("이 프로젝트에 없는 항목 번호다(#" + inDemo + ")");
		assertThat(retire(KIM, this.kim, third, inDemo).text()).contains("대신하는 항목이 이 프로젝트에 없다(#" + inDemo + ")");
	}

	@Test
	void 작업_기록은_누가_남겼는지와_근거_항목을_같이_적는다() throws Exception {
		long first = term(KIM, this.kim, "목록은 20건씩 준다");
		long second = term(KIM, this.kim, "쪽 번호는 page로 받는다");
		Map<String, Object> log = log("backend", "주문 목록 API 추가", "GET /orders 를 만들었다. 시험 4건 통과.");
		log.put("item_ids", List.of(first, second, first));
		log.put("branch", "feat/order-list");
		log.put("pr", "#12");

		ToolResult result = this.mcp.callTool("game", KIM, this.kim, "log_work", log);

		long id = logged(result);
		assertThat(result.text()).contains("근거 항목 2건을 연결했다");
		assertThat(this.jdbc.queryForMap("SELECT * FROM work_logs WHERE id = ?", id)).containsEntry("project", "game")
			.containsEntry("author", "kim")
			.containsEntry("agent_role", "backend")
			.containsEntry("summary", "주문 목록 API 추가")
			.containsEntry("branch", "feat/order-list")
			.containsEntry("pr", "#12")
			.containsEntry("next_role", null);
		assertThat(this.jdbc.queryForList("SELECT item_id FROM work_log_items WHERE log_id = ? ORDER BY item_id",
				Long.class, id))
			.containsExactly(first, second);
	}

	@Test
	void 다음_역할을_적으면_넘길_말도_있어야_한다() throws Exception {
		Map<String, Object> log = log("backend", "주문 API 완성", "응답 형식을 정했다.");
		log.put("next_role", "frontend");

		ToolResult withoutNote = this.mcp.callTool("game", KIM, this.kim, "log_work", log);
		assertThat(withoutNote.isError()).isTrue();
		assertThat(withoutNote.text()).startsWith("거절: 다음 역할이 있는데 넘길 말이 없다.").contains("handoff_note");

		log.put("handoff_note", "목록은 20건씩 온다. 다음 쪽은 next 로 준다.");
		ToolResult ok = this.mcp.callTool("game", KIM, this.kim, "log_work", log);
		assertThat(ok.text()).contains("다음 역할: frontend");
		assertThat(this.jdbc.queryForMap("SELECT next_role, handoff_note FROM work_logs WHERE id = ?", logged(ok)))
			.containsEntry("next_role", "frontend")
			.containsEntry("handoff_note", "목록은 20건씩 온다. 다음 쪽은 next 로 준다.");
	}

	@Test
	void 작업_기록은_없는_역할과_없는_항목_번호와_긴_글과_비밀_값을_거절하고_아무것도_남기지_않는다() throws Exception {
		long term = term(KIM, this.kim, "주문 상태는 영어 소문자로 적는다");
		long before = this.jdbc.queryForObject("SELECT count(*) FROM work_logs", Long.class);
		long linksBefore = this.jdbc.queryForObject("SELECT count(*) FROM work_log_items", Long.class);

		assertThat(call(log("devops", "s", "c")).text()).contains("이 프로젝트에 없는 역할이에요(devops)");
		Map<String, Object> badNext = log("backend", "s", "c");
		badNext.put("next_role", "ghost");
		badNext.put("handoff_note", "x");
		assertThat(call(badNext).text()).contains("이 프로젝트에 없는 역할이에요(ghost)").contains("next_role");
		Map<String, Object> badItem = log("backend", "s", "c");
		badItem.put("item_ids", List.of(term, 999999));
		assertThat(call(badItem).text()).contains("이 프로젝트에 없는 항목 번호다(#999999)");
		assertThat(call(log("backend", "가".repeat(201), "c")).text()).contains("요약은 1~200자다(지금 201자)");
		assertThat(call(log("backend", "s", "가".repeat(1001))).text()).contains("바뀐 것은 1~1000자다(지금 1001자)");
		assertThat(call(log("backend", "s", "")).text()).contains("바뀐 것은 1~1000자다(지금 0자)");
		Map<String, Object> longNote = log("backend", "s", "c");
		longNote.put("next_role", "frontend");
		longNote.put("handoff_note", "가".repeat(1001));
		assertThat(call(longNote).text()).contains("넘길 말은 1~1000자다(지금 1001자)");
		Map<String, Object> longBranch = log("backend", "s", "c");
		longBranch.put("branch", "b".repeat(201));
		assertThat(call(longBranch).text()).contains("브랜치 이름은 1~200자예요(지금 201자)");
		Map<String, Object> longPr = log("backend", "s", "c");
		longPr.put("pr", "1".repeat(201));
		assertThat(call(longPr).text()).contains("PR은 1~200자다(지금 201자)");
		assertThat(call(log("backend", "배포 키 교체", "새 키는 AKIA" + "ABCDEFGHIJKLMNOP" + " 이다")).text())
			.contains("비밀 값처럼 보이는 내용");

		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM work_logs", Long.class)).isEqualTo(before);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM work_log_items", Long.class)).isEqualTo(linksBefore);
	}

	@Test
	void 같은_규칙이_30일_안에_두_번_지적되면_검사로_바꾸자고_알린다() throws Exception {
		long rule = TestItems.added(this.mcp.callTool("game", KIM, this.kim, "add_item",
				TestItems.item("응답 시간은 로그에 남긴다 " + (++this.serial), "rule", "시험용 요약.", "common")));
		long notBinding = term(KIM, this.kim, "지적 대상이 아닌 용어");
		Map<String, Object> early = log("backend", "승인 전 규칙 지적", "리뷰에서 지적받았다.");
		early.put("slipped_ids", List.of(rule));
		assertThat(call(early).text()).contains("사람이 승인한 지켜야 할 것이 아니다");
		TestItems.approve(this.jdbc, rule, "lead");

		Map<String, Object> first = log("backend", "로그 빠뜨림 고침", "리뷰에서 응답 시간 로그가 없다고 지적받아 넣었다.");
		first.put("slipped_ids", List.of(rule));
		ToolResult once = this.mcp.callTool("game", KIM, this.kim, "log_work", first);
		long firstId = logged(once);
		assertThat(once.text()).doesNotContain("린트나 시험");
		assertThat(this.jdbc.queryForObject("SELECT slip FROM work_log_items WHERE log_id = ? AND item_id = ?", Integer.class,
				firstId, rule)).isEqualTo(1);

		Map<String, Object> second = log("backend", "또 로그 빠뜨림 고침", "같은 지적을 또 받았다.");
		second.put("slipped_ids", List.of(rule));
		second.put("item_ids", List.of(rule, notBinding));
		ToolResult twice = this.mcp.callTool("game", KIM, this.kim, "log_work", second);
		long secondId = logged(twice);
		assertThat(twice.text()).contains("규칙(#" + rule + ")은 30일 안에 2번 지적됐다").contains("린트나 시험");
		assertThat(this.jdbc.queryForObject("SELECT slip FROM work_log_items WHERE log_id = ? AND item_id = ?", Integer.class,
				secondId, notBinding)).isEqualTo(0);

		Map<String, Object> wrong = log("backend", "용어를 지적으로", "틀린 번호.");
		wrong.put("slipped_ids", List.of(notBinding));
		assertThat(call(wrong).text()).contains("slipped_ids");
	}

	private ToolResult call(Map<String, Object> log) throws Exception {
		ToolResult result = this.mcp.callTool("game", KIM, this.kim, "log_work", log);
		assertThat(result.isError()).as(result.text()).isTrue();
		return result;
	}

	private ToolResult retire(String token, String session, long id, long replacedBy) throws Exception {
		return this.mcp.callTool("game", token, session, "retire_item", Map.of("id", id, "replaced_by", replacedBy));
	}

	private long term(String token, String session, String title) throws Exception {
		return TestItems.added(this.mcp.callTool("game", token, session, "add_item",
				TestItems.item(title + " " + (++this.serial), "term", "시험용 요약.", "common")));
	}

	private static Map<String, Object> log(String role, String summary, String changed) {
		Map<String, Object> arguments = new HashMap<>();
		arguments.put("agent_role", role);
		arguments.put("summary", summary);
		arguments.put("changed", changed);
		return arguments;
	}

	private static long logged(ToolResult result) {
		assertThat(result.isError()).as(result.text()).isFalse();
		Matcher matcher = NEW_LOG.matcher(result.text());
		assertThat(matcher.find()).as(result.text()).isTrue();
		return Long.parseLong(matcher.group(1));
	}

}
