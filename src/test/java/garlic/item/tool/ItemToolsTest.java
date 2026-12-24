package garlic.item.tool;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;

import javax.sql.DataSource;

import garlic.McpTestClient.ToolResult;
import garlic.McpTestClient;
import garlic.TestDb;
import garlic.TestItems;
import garlic.brief.repository.BriefRepository;
import garlic.item.dto.ItemLineDto;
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
class ItemToolsTest {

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

	@Autowired
	private BriefRepository briefs;

	private McpTestClient mcp;

	private String kim;

	private String lee;

	@BeforeEach
	void 프로젝트와_세션을_만든다() throws Exception {
		TestItems.twoProjects(this.jdbc, this.dataSource);
		this.mcp = new McpTestClient(this.port);
		this.kim = this.mcp.openSession("game", KIM);
		this.lee = this.mcp.openSession("game", LEE);
	}

	@Test
	void 도구_목록에_세_도구가_나오고_읽는_도구에는_읽기_전용_표시가_붙는다() throws Exception {
		Map<String, JsonNode> tools = new HashMap<>();
		for (JsonNode tool : this.mcp.listTools("game", KIM, this.kim)) {
			tools.put(tool.get("name").asString(), tool);
		}

		assertThat(tools.get("get_item").get("annotations").get("readOnlyHint").asBoolean()).isTrue();
		assertThat(tools.get("search_items").get("annotations").get("readOnlyHint").asBoolean()).isTrue();
		assertThat(tools.get("add_item").get("annotations").get("readOnlyHint").asBoolean()).isFalse();
		assertThat(tools.get("add_item").get("inputSchema").get("properties").propertyNames())
			.containsExactlyInAnyOrder("title", "kind", "roles", "summary", "body", "reason", "replaces", "guard", "check");
		assertThat(tools.get("add_item").get("inputSchema").get("properties").get("roles").get("type").asString())
			.isEqualTo("array");
		assertThat(tools.get("search_items").get("inputSchema").get("properties").propertyNames())
			.containsExactlyInAnyOrder("query", "kind", "role", "status", "limit");
	}

	@Test
	void 용어는_바로_유효로_들어가고_누가_넣었는지는_토큰으로_정해진다() throws Exception {
		long id = TestItems.added(add(KIM, this.kim, TestItems.item("속도 단위는 m/s", "term", "모든 속도 값은 m/s로 적는다.", "common", "backend")));

		Map<String, Object> row = this.jdbc.queryForMap("SELECT * FROM items WHERE id = ?", id);
		assertThat(row).containsEntry("project", "game")
			.containsEntry("status", "valid")
			.containsEntry("author", "kim")
			.containsEntry("via", "agent")
			.containsEntry("approved_by", null);
		assertThat(this.jdbc.queryForList("SELECT role FROM item_roles WHERE item_id = ? ORDER BY role", String.class,
				id))
			.containsExactly("backend", "common");
		assertThat(this.jdbc.queryForList("SELECT `change` FROM item_history WHERE item_id = ?", String.class, id))
			.containsExactly("create");
	}

	@Test
	void 결정은_검토_필요로_들어가고_이유가_없으면_거절한다() throws Exception {
		Map<String, Object> decision = TestItems.item("서버는 AWS 한 대에 둔다", "decision", "t3.small 한 대로 시작한다.", "common");

		ToolResult withoutReason = add(KIM, this.kim, decision);
		assertThat(withoutReason.isError()).isTrue();
		assertThat(withoutReason.text()).startsWith("거절: 결정에는 이유가 필요하다.").contains("reason");

		decision.put("reason", "크레딧으로 3월까지 쓸 수 있다. Cloudflare는 Spring을 못 올려서 버렸다.");
		ToolResult ok = add(KIM, this.kim, decision);
		assertThat(ok.text()).contains("review(검토 필요)").contains("사람이 승인하기 전까지는 팀이 따르지 않는다");
		assertThat(this.jdbc.queryForObject("SELECT status FROM items WHERE id = ?", String.class, TestItems.added(ok)))
			.isEqualTo("review");
	}

	@Test
	void 제안에_숨긴_글자는_지우고_저장해_승인자가_본_글과_에이전트가_받는_글이_같다() throws Exception {
		String hidden = new String(new int[] { 0x200B, 0xE0041, 0xE0042 }, 0, 3);
		Map<String, Object> decision = TestItems.item("배포는 " + hidden + "사람이 한다", "decision", "에이전트는 올리지 않는다." + hidden, "common");
		decision.put("body", "첫 줄\n" + hidden + "둘째 줄");
		decision.put("reason", hidden + "사고를 줄인다.");

		long id = TestItems.added(add(KIM, this.kim, decision));

		assertThat(this.jdbc.queryForMap("SELECT title, summary, body, reason FROM items WHERE id = ?", id))
			.containsEntry("title", "배포는 사람이 한다")
			.containsEntry("summary", "에이전트는 올리지 않는다.")
			.containsEntry("body", "첫 줄\n둘째 줄")
			.containsEntry("reason", "사고를 줄인다.");
	}

	@Test
	void 없는_종류와_없는_역할은_쓸_수_있는_값을_알려_주며_거절한다() throws Exception {
		ToolResult noKind = add(KIM, this.kim, TestItems.item("t", "memo", "s", "common"));
		assertThat(noKind.isError()).isTrue();
		assertThat(noKind.text()).contains("이 프로젝트에 없는 종류예요(memo)").contains("contract, decision, game_design, rule, setting, term");

		ToolResult noRole = add(KIM, this.kim, TestItems.item("t", "term", "s", "common", "devops"));
		assertThat(noRole.isError()).isTrue();
		assertThat(noRole.text()).contains("이 프로젝트에 없는 역할이에요(devops)").contains("backend");

		ToolResult emptyRoles = add(KIM, this.kim, TestItems.item("t", "term", "s"));
		assertThat(emptyRoles.isError()).isTrue();
		assertThat(emptyRoles.text()).contains("역할이 하나 이상 필요해요");
	}

	@Test
	void 제목과_요약이_길면_지금_글자_수를_알려_주며_거절한다() throws Exception {
		ToolResult longTitle = add(KIM, this.kim, TestItems.item("가".repeat(121), "term", "s", "common"));
		assertThat(longTitle.isError()).isTrue();
		assertThat(longTitle.text()).contains("제목은 1~120자예요(지금 121자)");

		ToolResult longSummary = add(KIM, this.kim, TestItems.item("길이 시험", "term", "가".repeat(301), "common"));
		assertThat(longSummary.isError()).isTrue();
		assertThat(longSummary.text()).contains("요약은 1~300자예요(지금 301자)");

		assertThat(add(KIM, this.kim, TestItems.item("가".repeat(120), "term", "가".repeat(300), "common")).isError()).isFalse();
	}

	@Test
	void 비밀_값처럼_생긴_내용은_거절하고_환경_변수_이름은_받는다() throws Exception {
		Map<String, Object> leaked = TestItems.item("배포 토큰 위치", "term", "배포에 쓰는 토큰이다.", "backend");
		leaked.put("body", "ghp_" + "a1B2c3D4e5".repeat(4));
		ToolResult rejected = add(KIM, this.kim, leaked);
		assertThat(rejected.isError()).isTrue();
		assertThat(rejected.text()).contains("비밀 값처럼 보이는 내용");

		Map<String, Object> named = TestItems.item("배포 토큰은 환경 변수에 둔다", "term", "값은 GARLIC_TOKEN에 둔다.", "backend");
		named.put("body", "헤더에는 Authorization: Bearer ${GARLIC_TOKEN} 을 적는다. token=${GARLIC_TOKEN}");
		assertThat(add(KIM, this.kim, named).isError()).isFalse();
	}

	@Test
	void 제목이_같은_유효_항목이_있으면_그_번호를_알려_주며_거절한다() throws Exception {
		long first = TestItems.added(add(KIM, this.kim, TestItems.item("체력은 HP로 적는다", "term", "문서와 코드 모두 HP.", "common")));

		ToolResult again = add(LEE, this.lee, TestItems.item("체력은 HP로 적는다", "term", "다른 요약.", "common"));

		assertThat(again.isError()).isTrue();
		assertThat(again.text()).contains("제목이 같은 유효 항목이 이미 있다(#" + first + ")").contains("replaces");
	}

	@Test
	void 유효한_항목을_대신하자는_제안은_받고_유효가_아닌_항목을_대신하자는_제안은_거절한다() throws Exception {
		Map<String, Object> contract = TestItems.item("목록은 20건씩 준다", "contract", "API 목록 응답은 한 번에 20건.", "frontend",
				"backend");
		long proposal = TestItems.added(add(KIM, this.kim, contract));

		Map<String, Object> onReview = TestItems.item("목록은 50건씩 준다", "contract", "50건으로 늘린다.", "frontend");
		onReview.put("replaces", proposal);
		ToolResult notValid = add(LEE, this.lee, onReview);
		assertThat(notValid.isError()).isTrue();
		assertThat(notValid.text()).contains("대신할 항목이 유효가 아니다(#" + proposal + ", review(검토 필요))");

		TestItems.approve(this.jdbc, proposal, "lead");
		ToolResult accepted = add(LEE, this.lee, onReview);
		assertThat(accepted.isError()).isFalse();
		assertThat(accepted.text()).contains("대신하려는 항목: #" + proposal + ". 그 항목은 아직 유효하다.");
		assertThat(this.jdbc.queryForObject("SELECT replaces FROM items WHERE id = ?", Long.class, TestItems.added(accepted)))
			.isEqualTo(proposal);

		Map<String, Object> missing = TestItems.item("없는 것을 대신한다", "contract", "s", "frontend");
		missing.put("replaces", 999999);
		assertThat(add(LEE, this.lee, missing).text()).contains("대신할 항목이 이 프로젝트에 없다(#999999)");
	}

	@Test
	void 비슷한_유효_항목이_있으면_같이_알려_준다() throws Exception {
		long first = TestItems.added(add(KIM, this.kim, TestItems.item("점프는 2단까지 된다", "game_design", "공중에서 한 번 더.", "common")));

		ToolResult second = add(LEE, this.lee, TestItems.item("점프는 벽에서도 된다", "game_design", "벽 점프를 넣는다.", "common"));

		assertThat(second.isError()).isFalse();
		assertThat(second.text()).contains("비슷한 유효 항목이 있다").contains("#" + first + " | game_design | valid | 점프는 2단까지 된다");
	}

	@Test
	void 거절된_호출은_DB에_아무것도_남기지_않는다() throws Exception {
		long items = this.jdbc.queryForObject("SELECT count(*) FROM items", Long.class);
		long roles = this.jdbc.queryForObject("SELECT count(*) FROM item_roles", Long.class);
		long history = this.jdbc.queryForObject("SELECT count(*) FROM item_history", Long.class);

		add(KIM, this.kim, TestItems.item("이유 없는 결정", "decision", "s", "common"));
		add(KIM, this.kim, TestItems.item("없는 역할", "term", "s", "common", "ghost"));
		Map<String, Object> badReplaces = TestItems.item("없는 것을 대신", "term", "s", "common");
		badReplaces.put("replaces", 999999);
		add(KIM, this.kim, badReplaces);

		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM items", Long.class)).isEqualTo(items);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM item_roles", Long.class)).isEqualTo(roles);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM item_history", Long.class)).isEqualTo(history);
	}

	@Test
	void get_item은_항목_전체를_돌려주고_폐기된_항목이면_대신하는_번호를_알려_준다() throws Exception {
		Map<String, Object> input = TestItems.item("브랜치는 기능별로 나눈다", "decision", "기능 하나에 브랜치 하나.", "common");
		input.put("body", "이름은 feat/짧은-설명 으로 쓴다.");
		input.put("reason", "충돌을 줄인다. 한 브랜치에 모으는 안은 버렸다.");
		long old = TestItems.added(add(KIM, this.kim, input));

		String review = get(KIM, this.kim, old).text();
		assertThat(review).contains("#" + old + " | decision | review(검토 필요)")
			.contains("제목: 브랜치는 기능별로 나눈다")
			.contains("역할: common")
			.contains("이유: 충돌을 줄인다.")
			.contains("만든 사람: kim (agent)")
			.contains("아직 따르지 않는다")
			.contains("본문:\n이름은 feat/짧은-설명 으로 쓴다.");

		TestItems.approve(this.jdbc, old, "lead");
		assertThat(get(KIM, this.kim, old).text()).contains("valid(유효)").contains("승인: lead");

		Map<String, Object> next = TestItems.item("브랜치는 작업별로 나눈다", "decision", "작업 하나에 브랜치 하나.", "common");
		next.put("reason", "기능이 커서 나눈다.");
		next.put("replaces", old);
		long replacement = TestItems.added(add(LEE, this.lee, next));
		long now = System.currentTimeMillis() + 10_000;
		this.jdbc.update("UPDATE items SET status='retired', replaced_by=?, updated_at=?, updated_by='lead', "
				+ "updated_via='human' WHERE id=?", replacement, now, old);

		assertThat(get(KIM, this.kim, old).text()).contains("retired(폐기)")
			.contains("이 항목을 대신하는 항목: #" + replacement)
			.contains("폐기된 항목이다");
		assertThat(get(KIM, this.kim, replacement).text()).contains("대신하려는 항목: #" + old);
	}

	@Test
	void 다른_프로젝트의_항목은_번호를_알아도_열리지_않고_검색에도_나오지_않는다() throws Exception {
		String demo = this.mcp.openSession("demo", KIM);
		long inDemo = TestItems.added(this.mcp.callTool("demo", KIM, demo, "add_item",
				TestItems.item("데모에만 있는 용어", "term", "게임 프로젝트에서는 보이면 안 된다.", "common")));

		ToolResult fromGame = get(KIM, this.kim, inDemo);
		assertThat(fromGame.isError()).isTrue();
		assertThat(fromGame.text()).contains("이 프로젝트에 없는 항목 번호다(#" + inDemo + ")");
		assertThat(search(KIM, this.kim, Map.of("query", "데모에만")).text()).startsWith("결과 없음");
		assertThat(this.mcp.callTool("demo", KIM, demo, "search_items", Map.of("query", "데모에만")).text())
			.contains("#" + inDemo);
	}

	@Test
	void search_items는_따로_적지_않으면_유효_항목만_찾고_상태와_종류와_역할로_거른다() throws Exception {
		long term = TestItems.added(add(KIM, this.kim, TestItems.item("쿠폰 코드는 대문자로 적는다", "term", "쿠폰 코드 표기.", "frontend")));
		Map<String, Object> rule = TestItems.item("쿠폰은 주문당 한 장", "rule", "쿠폰 중복 사용을 막는다.", "backend");
		long review = TestItems.added(add(KIM, this.kim, rule));

		String byDefault = search(KIM, this.kim, Map.of("query", "쿠폰")).text();
		assertThat(byDefault).startsWith("1건").contains("#" + term + " | term | valid | 쿠폰 코드는 대문자로 적는다 | 쿠폰 코드 표기.");
		assertThat(byDefault).doesNotContain("#" + review + " ");

		assertThat(search(KIM, this.kim, Map.of("query", "쿠폰", "status", "review")).text())
			.contains("#" + review + " | rule | review");
		assertThat(search(KIM, this.kim, Map.of("query", "쿠폰", "kind", "rule")).text()).startsWith("결과 없음");
		assertThat(search(KIM, this.kim, Map.of("query", "쿠폰", "role", "frontend")).text()).contains("#" + term);
		assertThat(search(KIM, this.kim, Map.of("query", "쿠폰", "role", "backend")).text()).startsWith("결과 없음");
	}

	@Test
	void search_items는_본문도_찾고_퍼센트와_밑줄을_글자_그대로_찾는다() throws Exception {
		Map<String, Object> withBody = TestItems.item("응답 시간 목표", "term", "목표 값.", "backend");
		withBody.put("body", "p95 응답은 300ms 안쪽. 성공률은 99.9% 이상. 키 이름은 snake_case.");
		long id = TestItems.added(add(KIM, this.kim, withBody));

		assertThat(search(KIM, this.kim, Map.of("query", "300ms")).text()).contains("#" + id);
		assertThat(search(KIM, this.kim, Map.of("query", "99.9%")).text()).contains("#" + id);
		assertThat(search(KIM, this.kim, Map.of("query", "snake_case")).text()).contains("#" + id);
		assertThat(search(KIM, this.kim, Map.of("query", "snakeXcase")).text()).startsWith("결과 없음");
		assertThat(search(KIM, this.kim, Map.of("query", "%")).text()).contains("#" + id);
	}

	@Test
	void search_items는_띄어_쓴_낱말이_흩어져_있어도_모두_든_항목을_찾는다() throws Exception {
		Map<String, Object> both = TestItems.item("나루토큰은 90일 뒤 만료돼요", "term", "로그인 자격.", "backend");
		long id = TestItems.added(add(KIM, this.kim, both));
		Map<String, Object> apart = TestItems.item("나루토큰 앞머리", "term", "표기.", "backend");
		apart.put("body", "만료 시각은 응답에 없다.");
		long other = TestItems.added(add(KIM, this.kim, apart));
		long one = TestItems.added(add(KIM, this.kim, TestItems.item("나루토큰만 적은 항목", "term", "표기.", "backend")));

		String found = search(KIM, this.kim, Map.of("query", " 만료  나루토큰 만료 ")).text();

		assertThat(found).startsWith("2건\n").contains("#" + id + " ").contains("#" + other + " ").doesNotContain("#" + one + " ");
		assertThat(search(KIM, this.kim, Map.of("query", "만료\u00A0나루토큰\u3000만료")).text()).isEqualTo(found);
	}

	@Test
	void search_items는_모두_든_항목이_없으면_낱말이_많이_든_항목부터_알리고_준다() throws Exception {
		long two = TestItems.added(add(KIM, this.kim, TestItems.item("다람배포 순서와 다람백업", "term", "표기.", "backend")));
		long one = TestItems.added(add(KIM, this.kim, TestItems.item("다람배포만 적은 항목", "term", "표기.", "backend")));

		String found = search(KIM, this.kim, Map.of("query", "다람배포 다람백업 없는낱말이다")).text();

		assertThat(found).startsWith("낱말이 모두 든 항목은 없다. 낱말 일부가 든 항목 2건을 많이 든 것부터 준다.\n")
			.containsSubsequence("#" + two + " ", "#" + one + " ");
		assertThat(search(KIM, this.kim, Map.of("query", "다람배포 다람백업 없는낱말이다", "limit", 1)).text())
			.contains("#" + two + " ").doesNotContain("#" + one + " ");
		assertThat(search(KIM, this.kim, Map.of("query", "없는낱말이다 이것도없다")).text()).startsWith("결과 없음");
		assertThat(search(KIM, this.kim, Map.of("query", "\u3000\u00A0")).text()).startsWith("거절: 검색어가 비어 있다.");
	}

	@Test
	void search_items는_낱말이_아주_많아도_앞의_여덟_개로_찾는다() throws Exception {
		long id = TestItems.added(add(KIM, this.kim, TestItems.item("긴말 하나 둘 셋 넷 다섯 여섯 일곱", "term", "표기.", "backend")));

		assertThat(search(KIM, this.kim, Map.of("query", "ㄱ1 ㄱ2 ㄱ3 ㄱ4 ㄱ5 ㄱ6 ㄱ7 ㄱ8 ㄱ9")).text()).startsWith("결과 없음")
			.endsWith("쓰지 않은 낱말: 1개.");
		assertThat(search(KIM, this.kim, Map.of("query", "긴말 ABC abc Abc 하나 둘 셋 넷 다섯 여섯 일곱")).text())
			.endsWith("일곱 | 표기.")
			.contains("낱말 일부가 든 항목 1건").contains("쓰지 않은 낱말: 1개.");
		assertThat(search(KIM, this.kim, Map.of("query", "긴말 하나 둘 셋 넷 다섯 여섯 일곱 " + "버릴말 또버릴말 ".repeat(500))).text())
			.startsWith("1건\n낱말이 많아 앞의 것만 썼다. 쓰지 않은 낱말: 2개.\n").contains("#" + id + " ");
	}

	@Test
	void search_items는_건수를_8건으로_시작해_25건까지만_돌려준다() throws Exception {
		for (int i = 1; i <= 27; i++) {
			add(KIM, this.kim, TestItems.item("건수 시험 " + i + "번", "term", "건수를 세는 항목.", "qa"));
		}

		assertThat(search(KIM, this.kim, Map.of("query", "건수 시험")).text()).startsWith("8건");
		assertThat(search(KIM, this.kim, Map.of("query", "건수 시험", "limit", 20)).text()).startsWith("20건");
		assertThat(search(KIM, this.kim, Map.of("query", "건수 시험", "limit", 100)).text()).startsWith("25건");
	}

	@Test
	void search_items는_빈_검색어와_없는_종류와_없는_역할과_없는_상태를_거절한다() throws Exception {
		assertThat(search(KIM, this.kim, Map.of("query", "  ")).text()).startsWith("거절: 검색어가 비어 있다.");
		assertThat(search(KIM, this.kim, Map.of("query", "x", "kind", "memo")).text()).contains("없는 종류예요(memo)");
		assertThat(search(KIM, this.kim, Map.of("query", "x", "role", "ghost")).text()).contains("없는 역할이에요(ghost)");
		ToolResult badStatus = search(KIM, this.kim, Map.of("query", "x", "status", "done"));
		assertThat(badStatus.isError()).isTrue();
		assertThat(badStatus.text()).contains("valid, review, retired 중 하나");
	}

	@Test
	void 사람이_승인한_항목은_종류의_사람_승인을_꺼도_지켜야_할_것으로_남고_에이전트가_폐기하지_못한다() throws Exception {
		long rule = TestItems.added(add(KIM, this.kim, TestItems.item("커밋 메시지는 한국어로 적는다", "rule", "팀 약속.", "common")));
		TestItems.approve(this.jdbc, rule, "lead");
		this.jdbc.update("UPDATE kinds SET needs_approval = 0 WHERE project = 'game' AND `key` = 'rule'");
		try {
			assertThat(this.briefs.binding("game", "backend")).extracting(ItemLineDto::id).contains(rule);
			assertThat(this.briefs.reference("game", "backend", 100)).extracting(ItemLineDto::id).doesNotContain(rule);

			long next = TestItems.added(add(KIM, this.kim, TestItems.item("커밋 메시지는 영어로 적는다", "rule", "바뀐 약속.", "common")));
			ToolResult retired = this.mcp.callTool("game", KIM, this.kim, "retire_item", Map.of("id", rule, "replaced_by", next));
			assertThat(retired.isError()).isTrue();
			assertThat(retired.text()).startsWith("거절: 사람이 승인한 항목은 에이전트가 폐기하지 못한다(승인: lead).")
				.contains("add_item의 replaces");
			assertThat(this.jdbc.queryForObject("SELECT status FROM items WHERE id = ?", String.class, rule)).isEqualTo("valid");
		}
		finally {
			this.jdbc.update("UPDATE kinds SET needs_approval = 1 WHERE project = 'game' AND `key` = 'rule'");
		}
	}

	@Test
	void 승인이_필요한_종류의_항목은_승인_전이고_종류를_꺼_두었어도_에이전트가_폐기하지_못한다() throws Exception {
		long term = TestItems.added(add(KIM, this.kim, TestItems.item("레벨은 1부터 센다", "term", "0은 없다.", "common")));
		long next = TestItems.added(add(KIM, this.kim, TestItems.item("레벨은 0부터 센다", "term", "0이 처음.", "common")));
		assertThat(this.jdbc.queryForObject("SELECT approved_by FROM items WHERE id = ?", String.class, term)).isNull();
		this.jdbc.update("UPDATE kinds SET needs_approval = 1, active = 0 WHERE project = 'game' AND `key` = 'term'");
		try {
			ToolResult retired = this.mcp.callTool("game", KIM, this.kim, "retire_item", Map.of("id", term, "replaced_by", next));
			assertThat(retired.isError()).isTrue();
			assertThat(retired.text()).startsWith("거절: 승인이 필요한 종류(").contains("add_item의 replaces");
			assertThat(this.jdbc.queryForObject("SELECT status FROM items WHERE id = ?", String.class, term)).isEqualTo("valid");
		}
		finally {
			this.jdbc.update("UPDATE kinds SET needs_approval = 0, active = 1 WHERE project = 'game' AND `key` = 'term'");
		}
	}

	@Test
	void 이미_다른_유효_항목이_대신하는_항목을_또_대신하자면_그_항목을_알려_주며_거절한다() throws Exception {
		long old = TestItems.added(add(KIM, this.kim, TestItems.item("맵 단위는 타일이다", "term", "한 칸이 한 타일.", "common")));
		Map<String, Object> first = TestItems.item("맵 단위는 미터다", "term", "한 칸이 1m.", "common");
		first.put("replaces", old);
		long replacing = TestItems.added(add(KIM, this.kim, first));

		Map<String, Object> second = TestItems.item("맵 단위는 픽셀이다", "term", "한 칸이 32px.", "common");
		second.put("replaces", old);
		ToolResult refused = add(LEE, this.lee, second);

		assertThat(refused.isError()).isTrue();
		assertThat(refused.text()).startsWith("거절: 대신할 항목(#" + old + ")을 이미 대신하는 유효 항목이 있다(#" + replacing + ").")
			.doesNotContain("DB 규칙");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM items WHERE replaces = ?", Long.class, old)).isEqualTo(1);
	}

	@Test
	void 승인_없이_들어가는_항목은_사람이_승인하는_항목을_대신하지_못해_정식_제안을_막지_않는다() throws Exception {
		long rule = TestItems.added(add(KIM, this.kim, TestItems.item("배포는 화요일에 한다", "rule", "팀 약속.", "common")));
		TestItems.approve(this.jdbc, rule, "lead");

		Map<String, Object> term = TestItems.item("배포일은 수요일이다", "term", "참고.", "common");
		term.put("replaces", rule);
		ToolResult refused = add(LEE, this.lee, term);
		assertThat(refused.isError()).isTrue();
		assertThat(refused.text()).startsWith("거절: 사람이 승인하는 항목(#" + rule + ")은 승인 없이 들어가는 종류(");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM items WHERE replaces = ?", Long.class, rule)).isZero();

		Map<String, Object> proposal = TestItems.item("배포는 목요일에 한다", "rule", "바꾸자는 제안.", "common");
		proposal.put("replaces", rule);
		assertThat(add(LEE, this.lee, proposal).isError()).isFalse();
	}

	@Test
	void 사람이_승인한_항목은_종류의_사람_승인을_꺼도_승인_없는_항목으로_대신하지_못한다() throws Exception {
		long rule = TestItems.added(add(KIM, this.kim, TestItems.item("리뷰는 하루 안에 한다", "rule", "팀 약속.", "common")));
		TestItems.approve(this.jdbc, rule, "lead");
		this.jdbc.update("UPDATE kinds SET needs_approval = 0 WHERE project = 'game' AND `key` = 'rule'");
		try {
			Map<String, Object> next = TestItems.item("리뷰는 이틀 안에 한다", "rule", "바뀐 약속.", "common");
			next.put("replaces", rule);
			assertThat(add(KIM, this.kim, next).text()).startsWith("거절: 사람이 승인하는 항목(#" + rule + ")은");
		}
		finally {
			this.jdbc.update("UPDATE kinds SET needs_approval = 1 WHERE project = 'game' AND `key` = 'rule'");
		}
	}

	@Test
	void 본문은_20000자_이유는_2000자까지_받고_넘으면_지금_글자_수를_알려_주며_거절한다() throws Exception {
		Map<String, Object> longBody = TestItems.item("본문 길이 경계", "term", "s", "common");
		longBody.put("body", "가".repeat(20_001));
		ToolResult bodyRefused = add(KIM, this.kim, longBody);
		assertThat(bodyRefused.isError()).isTrue();
		assertThat(bodyRefused.text()).contains("본문은 20000자까지예요(지금 20001자)");

		Map<String, Object> longReason = TestItems.item("이유 길이 경계", "decision", "s", "common");
		longReason.put("reason", "가".repeat(2_001));
		ToolResult reasonRefused = add(KIM, this.kim, longReason);
		assertThat(reasonRefused.isError()).isTrue();
		assertThat(reasonRefused.text()).contains("이유는 2000자까지예요(지금 2001자)");

		longBody.put("body", "가".repeat(20_000));
		TestItems.added(add(KIM, this.kim, longBody));
		longReason.put("reason", "가".repeat(2_000));
		TestItems.added(add(KIM, this.kim, longReason));
	}

	@Test
	void search_items는_꺼_둔_종류로도_거른다() throws Exception {
		long id = TestItems.added(add(KIM, this.kim, TestItems.item("꺼질종류 대시는 두 번까지", "game_design", "대시 횟수.", "common")));
		this.jdbc.update("UPDATE kinds SET active = 0 WHERE project = 'game' AND `key` = 'game_design'");
		try {
			ToolResult found = search(KIM, this.kim, Map.of("query", "꺼질종류", "kind", "game_design"));
			assertThat(found.isError()).as(found.text()).isFalse();
			assertThat(found.text()).contains("#" + id + " | game_design");
		}
		finally {
			this.jdbc.update("UPDATE kinds SET active = 1 WHERE project = 'game' AND `key` = 'game_design'");
		}
	}

	private ToolResult add(String token, String session, Map<String, Object> arguments) throws Exception {
		return this.mcp.callTool("game", token, session, "add_item", arguments);
	}

	private ToolResult get(String token, String session, long id) throws Exception {
		return this.mcp.callTool("game", token, session, "get_item", Map.of("id", id));
	}

	private ToolResult search(String token, String session, Map<String, Object> arguments) throws Exception {
		return this.mcp.callTool("game", token, session, "search_items", arguments);
	}


	@Test
	void 지키는_검사는_승인할_종류에만_제안하고_승인_전에는_brief가_믿지_않는다() throws Exception {
		Map<String, Object> rule = TestItems.item("목록 API는 20건씩 준다", "rule", "시험이 본다.", "backend");
		rule.put("guard", "test");
		rule.put("check", "src/test/java/garlic/PagesTest.java");
		ToolResult added = this.mcp.callTool("game", KIM, this.kim, "add_item", rule);
		long id = TestItems.added(added);
		assertThat(added.text()).contains("지키는 검사(test)도 사람이 승인해야 믿는다");
		assertThat(this.jdbc.queryForObject("SELECT guard_kind FROM items WHERE id = ?", String.class, id)).isEqualTo("test");
		assertThat(this.briefs.bindingGuards("game", "backend")).isEmpty();
		Map<String, Object> get = new HashMap<>();
		get.put("id", id);
		assertThat(this.mcp.callTool("game", KIM, this.kim, "get_item", get).text())
			.contains("지키는 검사: test src/test/java/garlic/PagesTest.java (제안, 승인 전)");

		Map<String, Object> term = TestItems.item("방: 게임 한 판 묶음", "term", "용어.", "backend");
		term.put("guard", "lint");
		term.put("check", "eslint");
		ToolResult refused = this.mcp.callTool("game", KIM, this.kim, "add_item", term);
		assertThat(refused.isError()).isTrue();
		assertThat(refused.text()).contains("지키는 검사를 적지 않는다");

		Map<String, Object> wrong = TestItems.item("훅 이름이 틀린 규칙", "rule", "요약.", "backend");
		wrong.put("guard", "human");
		wrong.put("check", "x");
		assertThat(this.mcp.callTool("game", KIM, this.kim, "add_item", wrong).text()).contains("lint, test, hook");
		Map<String, Object> half = TestItems.item("검사 위치가 없는 규칙", "rule", "요약.", "backend");
		half.put("guard", "test");
		assertThat(this.mcp.callTool("game", KIM, this.kim, "add_item", half).text()).contains("검사 위치는");
	}

}
