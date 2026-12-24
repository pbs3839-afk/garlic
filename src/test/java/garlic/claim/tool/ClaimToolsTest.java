package garlic.claim.tool;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.text.Normalizer;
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
class ClaimToolsTest {

	private static final String KIM = "test-token-kim";

	private static final String LEE = "test-token-lee";

	private static final long HOUR = 3_600_000L;

	private static final Pattern CLAIM = Pattern.compile("#(\\d+)");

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

	@BeforeEach
	void 프로젝트와_세션을_만든다() throws Exception {
		TestItems.twoProjects(this.jdbc, this.dataSource);
		this.mcp = new McpTestClient(this.port);
		this.kim = this.mcp.openSession("game", KIM);
		this.lee = this.mcp.openSession("game", LEE);
	}

	@Test
	void 도구_목록에_두_도구와_입력값이_나온다() throws Exception {
		Map<String, JsonNode> tools = new HashMap<>();
		for (JsonNode tool : this.mcp.listTools("game", KIM, this.kim)) {
			tools.put(tool.get("name").asString(), tool);
		}

		assertThat(tools.get("claim_area").get("annotations").get("readOnlyHint").asBoolean()).isFalse();
		assertThat(tools.get("claim_area").get("inputSchema").get("properties").propertyNames())
			.containsExactlyInAnyOrder("agent_role", "branch", "areas", "summary", "hours", "task_id");
		assertThat(tools.get("claim_area").get("inputSchema").get("required")).hasSize(4);
		// 만료를 늘리는 것은 훅뿐이라, 훅 없는 에이전트가 저절로 늘어난다고 믿지 않게 적는다
		assertThat(tools.get("claim_area").get("inputSchema").get("properties").get("hours").get("description").asString())
			.contains("훅이 없으면 저절로 늘지 않으니");
		assertThat(tools.get("release_area").get("inputSchema").get("properties").propertyNames())
			.containsExactly("branch");
	}

	@Test
	void 등록하면_표시와_영역이_들어가고_주인은_토큰으로_정해진다() throws Exception {
		long before = System.currentTimeMillis();

		ToolResult result = claim(KIM, this.kim, "feat/t1", "로그인 API 만들기", null, "t1/server/auth", " t1/web/login ",
				"t1/server/auth");

		long id = claimed(result);
		assertThat(result.text()).startsWith("등록한 작업 중 표시: #" + id + ".")
			.contains("- 브랜치: feat/t1")
			.contains("- 하는 일: 로그인 API 만들기")
			.contains("- 영역: t1/server/auth, t1/web/login")
			.contains("log_work에 branch를 적어 푼다")
			.doesNotContain("최근 7일 안에 끝난 작업");
		Map<String, Object> row = this.jdbc.queryForMap("SELECT * FROM work_claims WHERE id = ?", id);
		assertThat(row).containsEntry("project", "game")
			.containsEntry("author", "kim")
			.containsEntry("agent_role", "backend")
			.containsEntry("branch", "feat/t1")
			.containsEntry("status", "active");
		long life = (Long) row.get("expires_at") - (Long) row.get("created_at");
		assertThat(life).isEqualTo(1 * HOUR);
		assertThat((Long) row.get("created_at")).isBetween(before, System.currentTimeMillis());
		assertThat(areas(id)).containsExactly("t1/server/auth", "t1/web/login");
	}

	@Test
	void 같은_브랜치로_다시_부르면_표시는_그대로고_영역만_늘어난다() throws Exception {
		long id = claimed(claim(KIM, this.kim, "feat/t2", "주문 API", 1, "t2/server/order"));
		long firstExpiry = this.jdbc.queryForObject("SELECT expires_at FROM work_claims WHERE id = ?", Long.class, id);

		ToolResult more = claim(KIM, this.kim, "feat/t2", "다른 말을 적어도 처음 것이 남는다", 6, "t2/server/order", "t2/web/order");

		assertThat(more.isError()).as(more.text()).isFalse();
		assertThat(more.text()).startsWith("내 표시에 영역을 더했다: #" + id + ". 더한 영역: t2/web/order.")
			.contains("- 하는 일: 주문 API")
			.contains("- 영역: t2/server/order, t2/web/order");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM work_claims WHERE branch = 'feat/t2'", Long.class))
			.isEqualTo(1);
		long extended = this.jdbc.queryForObject("SELECT expires_at FROM work_claims WHERE id = ?", Long.class, id);
		assertThat(extended).isGreaterThan(firstExpiry + 4 * HOUR);
		claim(KIM, this.kim, "feat/t2", "주문 API", 1, "t2/web/order");
		assertThat(this.jdbc.queryForObject("SELECT expires_at FROM work_claims WHERE id = ?", Long.class, id))
			.isEqualTo(extended);

		ToolResult same = claim(KIM, this.kim, "feat/t2", "주문 API", null, "t2/web/order");
		assertThat(same.text()).startsWith("이미 내 표시가 잡은 영역이다: #" + id + ". 더한 영역은 없다.");
	}

	@Test
	void 살아_있는_다른_표시와_겹치면_누구의_표시인지_알려_주고_하나도_등록하지_않는다() throws Exception {
		long kims = claimed(claim(KIM, this.kim, "feat/t3", "결제 모듈 고치기", null, "t3/server/pay"));
		long claims = count("work_claims");
		long areas = count("work_claim_areas");

		ToolResult below = claim(LEE, this.lee, "feat/t3-lee", "결제 화면", null, "t3/web/pay", "t3/server/pay/card.ts");
		assertThat(below.isError()).isTrue();
		assertThat(below.text())
			.startsWith("거절: 살아 있는 다른 표시와 겹쳐서 하나도 등록하지 않았다(t3/server/pay/card.ts). kim의 표시(#" + kims + ")")
			.contains("역할 backend")
			.contains("브랜치 feat/t3")
			.contains("하는 일 \"결제 모듈 고치기\"")
			.contains("영역 t3/server/pay.")
			.contains("그 영역을 고치지 않고 사람에게 알린다");
		assertThat(claim(LEE, this.lee, "feat/t3-lee", "결제 화면", null, "t3/server").isError()).isTrue();
		assertThat(claim(LEE, this.lee, "feat/t3-lee", "결제 화면", null, "T3/Server/Pay").isError()).isTrue();
		ToolResult otherBranch = claim(KIM, this.kim, "feat/t3-b", "결제 시험", null, "t3/server/pay/test");
		assertThat(otherBranch.text()).contains("내 주인(kim)이 다른 브랜치에서 등록한 표시(#" + kims + ")");

		assertThat(count("work_claims")).isEqualTo(claims);
		assertThat(count("work_claim_areas")).isEqualTo(areas);

		assertThat(claim(LEE, this.lee, "feat/t3-lee", "결제 화면", null, "t3/server/pay2").isError()).isFalse();
	}

	@Test
	void 규칙에_어긋난_입력은_이유와_고치는_방법을_알려_주고_아무것도_남기지_않는다() throws Exception {
		long claims = count("work_claims");

		assertThat(rejected("backend", "feat/t4", "s", null, "t4").text()).contains("영역이 너무 넓어요(t4)")
			.contains("두 단계 이상 내려간 경로");
		assertThat(rejected("backend", "feat/t4", "s", null, "t4/src/*.ts").text()).contains("*가 든 경로는 받지 않아요");
		assertThat(rejected("backend", "feat/t4", "s", null, "t4/../secret").text()).contains("경로에 빈 칸, ., .. 이 끼어 있어요");
		assertThat(rejected("backend", "feat/t4", "s", null, "/t4/src").text()).contains("경로가 /로 시작하거나 끝나요");
		assertThat(rejected("backend", "feat/t4", "s", null, "t4/src/").text()).contains("경로가 /로 시작하거나 끝나요");
		assertThat(rejected("backend", "feat/t4", "s", null, "t4\\src").text()).contains("경로에 \\ 가 있어요");
		assertThat(rejected("backend", "feat/t4", "s", null, "t4/" + "a".repeat(300)).text()).contains("경로는 1~300자예요");
		assertThat(rejected("backend", "feat/t4", "s", null).text()).contains("영역이 하나 이상 필요해요");
		String[] eleven = new String[11];
		for (int i = 0; i < eleven.length; i++) {
			eleven[i] = "t4/many/" + i;
		}
		assertThat(rejected("backend", "feat/t4", "s", null, eleven).text()).contains("영역은 한 번에 10개까지예요(지금 11개)");
		assertThat(rejected("devops", "feat/t4", "s", null, "t4/src/a").text()).contains("이 프로젝트에 없는 역할이에요(devops)");
		assertThat(rejected("backend", "", "s", null, "t4/src/a").text()).contains("브랜치 이름은 1~200자예요(지금 0자)");
		assertThat(rejected("backend", "feat/t4", "가".repeat(201), null, "t4/src/a").text())
			.contains("하는 일은 1~200자예요(지금 201자)");
		assertThat(rejected("backend", "feat/t4", "s", 25, "t4/src/a").text()).contains("유지 시간은 1~24시간이에요(지금 25시간)");
		assertThat(rejected("backend", "feat/t4", "s", 0, "t4/src/a").text()).contains("유지 시간은 1~24시간이에요(지금 0시간)");

		assertThat(count("work_claims")).isEqualTo(claims);
	}

	@Test
	void 직접_풀면_풀린_영역을_알려_주고_그_영역을_남이_잡을_수_있다() throws Exception {
		long id = claimed(claim(KIM, this.kim, "feat/t5", "검색 고치기", null, "t5/server/search", "t5/web/search"));

		ToolResult byLee = this.mcp.callTool("game", LEE, this.lee, "release_area", Map.of("branch", "feat/t5"));
		assertThat(byLee.isError()).isTrue();
		assertThat(byLee.text()).startsWith("거절: 그 브랜치에 살아 있는 내 표시가 없다(feat/t5).");
		assertThat(this.jdbc.queryForObject("SELECT status FROM work_claims WHERE id = ?", String.class, id))
			.isEqualTo("active");

		ToolResult released = this.mcp.callTool("game", KIM, this.kim, "release_area", Map.of("branch", "feat/t5"));
		assertThat(released.isError()).as(released.text()).isFalse();
		assertThat(released.text()).isEqualTo("푼 작업 중 표시: #" + id + ". 풀린 영역: t5/server/search, t5/web/search.");
		assertThat(this.jdbc.queryForMap("SELECT status, released_by, release_reason, log_id FROM work_claims WHERE id = ?",
				id))
			.containsEntry("status", "released")
			.containsEntry("released_by", "kim")
			.containsEntry("release_reason", "manual")
			.containsEntry("log_id", null);

		ToolResult again = this.mcp.callTool("game", KIM, this.kim, "release_area", Map.of("branch", "feat/t5"));
		assertThat(again.isError()).isTrue();
		assertThat(again.text()).contains("살아 있는 내 표시가 없다(feat/t5)");

		ToolResult next = claim(LEE, this.lee, "feat/t5-lee", "검색 화면", null, "t5/server/search/index.ts");
		assertThat(next.isError()).as(next.text()).isFalse();
		assertThat(next.text()).contains("이 영역에서 최근 7일 안에 끝난 작업이다. 합쳐졌는지 확인하고 최신 코드에서 시작한다.")
			.contains("- kim | 방금 | feat/t5 | 작업을 끝냈다 | 영역 t5/server/search");
	}

	@Test
	void 작업_기록에_브랜치를_적으면_그_브랜치의_내_표시가_풀린다() throws Exception {
		long id = claimed(claim(KIM, this.kim, "feat/t6", "알림 보내기", null, "t6/server/notify"));
		long kept = claimed(claim(KIM, this.kim, "feat/t6-keep", "알림 화면", null, "t6/web/notify"));
		long lees = claimed(claim(LEE, this.lee, "feat/t6", "같은 이름의 브랜치", null, "t6/docs/notify"));

		Map<String, Object> keep = log("frontend", "알림 화면 초안", "화면 틀만 잡았다.", "feat/t6-keep");
		keep.put("keep_claim", true);
		ToolResult keptResult = this.mcp.callTool("game", KIM, this.kim, "log_work", keep);
		assertThat(keptResult.isError()).as(keptResult.text()).isFalse();
		assertThat(keptResult.text()).contains("작업 중 표시는 풀지 않았다").doesNotContain("푼 작업 중 표시");
		assertThat(status(kept)).isEqualTo("active");

		ToolResult done = this.mcp.callTool("game", KIM, this.kim, "log_work",
				log("backend", "알림 API 추가", "POST /notify 를 만들었다.", "feat/t6"));
		assertThat(done.isError()).as(done.text()).isFalse();
		assertThat(done.text()).contains("푼 작업 중 표시: #" + id + " (풀린 영역: t6/server/notify).");
		Map<String, Object> row = this.jdbc
			.queryForMap("SELECT status, released_by, release_reason, log_id FROM work_claims WHERE id = ?", id);
		assertThat(row).containsEntry("status", "released")
			.containsEntry("released_by", "kim")
			.containsEntry("release_reason", "done");
		Matcher logged = Pattern.compile("남긴 작업 기록: #(\\d+)").matcher(done.text());
		assertThat(logged.find()).isTrue();
		assertThat(row.get("log_id")).isEqualTo(Long.parseLong(logged.group(1)));
		assertThat(status(lees)).isEqualTo("active");

		ToolResult none = this.mcp.callTool("game", KIM, this.kim, "log_work",
				log("backend", "문서 고침", "오타를 고쳤다.", "feat/t6-none"));
		assertThat(none.isError()).as(none.text()).isFalse();
		assertThat(none.text()).doesNotContain("작업 중 표시");
	}

	@Test
	void 만료된_표시는_없는_것으로_치고_새로_등록할_때_해제로_정리된다() throws Exception {
		long expired = claimed(claim(KIM, this.kim, "feat/t7", "오래 걸린 작업", null, "t7/server/slow"));
		expire(expired);

		ToolResult byLee = claim(LEE, this.lee, "feat/t7-lee", "이어서 하기", null, "t7/server/slow/a.ts");
		assertThat(byLee.isError()).as(byLee.text()).isFalse();
		assertThat(byLee.text()).contains("- kim | ").contains("feat/t7 | 표시가 만료됐다. 작업이 끝났는지는 알 수 없다");
		assertThat(this.jdbc.queryForMap("SELECT status, released_by, release_reason FROM work_claims WHERE id = ?",
				expired))
			.containsEntry("status", "released")
			.containsEntry("released_by", "system")
			.containsEntry("release_reason", "expired");

		long again = claimed(claim(KIM, this.kim, "feat/t7", "다시 시작", null, "t7/server/other"));
		assertThat(again).isNotEqualTo(expired);
	}

	@Test
	void 경로_확인_주소는_비어_있음과_내_표시와_남의_표시와_만료된_내_표시를_가린다() throws Exception {
		long id = claimed(claim(KIM, this.kim, "feat/t8", "프로필 고치기", 1, "t8/server/profile"));
		// 기본 유지 시간과 같은 1시간짜리라 확인이 늘릴 것이 없다. 만료가 5분 남은 것으로 당겨 둔다.
		this.jdbc.update("UPDATE work_claims SET expires_at = ? WHERE id = ?", System.currentTimeMillis() + 5 * 60_000L, id);
		long before = this.jdbc.queryForObject("SELECT expires_at FROM work_claims WHERE id = ?", Long.class, id);

		JsonNode free = check(KIM, "t8/server/other/a.ts", "feat/t8", 200);
		assertThat(free.get("result").asString()).isEqualTo("free");
		assertThat(free.get("claim").isNull()).isTrue();

		JsonNode mine = check(KIM, "t8/server/profile/avatar.ts", "feat/t8", 200);
		assertThat(mine.get("result").asString()).isEqualTo("mine");
		assertThat(mine.get("claim").get("id").asLong()).isEqualTo(id);
		long after = this.jdbc.queryForObject("SELECT expires_at FROM work_claims WHERE id = ?", Long.class, id);
		assertThat(after).isGreaterThan(before + HOUR / 2);
		assertThat(mine.get("claim").get("expiresAt").asLong()).isEqualTo(after);

		JsonNode taken = check(LEE, "T8/server/profile/avatar.ts", "feat/t8-lee", 200);
		assertThat(taken.get("result").asString()).isEqualTo("taken");
		assertThat(taken.get("claim").get("owner").asString()).isEqualTo("kim");
		assertThat(taken.get("claim").get("role").asString()).isEqualTo("backend");
		assertThat(taken.get("claim").get("summary").asString()).isEqualTo("프로필 고치기");
		assertThat(taken.get("claim").get("areas").get(0).asString()).isEqualTo("t8/server/profile");
		assertThat(taken.get("message").asString()).contains("kim의 표시(#" + id + ")").contains("고치지 않고 사람에게 알린다");
		assertThat(check(KIM, "t8/server/profile", "feat/t8-b", 200).get("result").asString()).isEqualTo("taken");
		assertThat(this.jdbc.queryForObject("SELECT expires_at FROM work_claims WHERE id = ?", Long.class, id))
			.isEqualTo(after);

		expire(id);
		JsonNode expired = check(KIM, "t8/server/profile/avatar.ts", "feat/t8", 200);
		assertThat(expired.get("result").asString()).isEqualTo("mine_expired");
		assertThat(expired.get("message").asString()).contains("내 표시(#" + id + ")가 만료됐다").contains("claim_area");
		assertThat(check(LEE, "t8/server/profile/avatar.ts", "feat/t8-lee", 200).get("result").asString())
			.isEqualTo("free");
	}

	@Test
	void 한글_경로는_풀어_쓴_꼴로_와도_같은_경로로_본다() throws Exception {
		String composed = "t11/문서/설계";
		String decomposed = Normalizer.normalize(composed, Normalizer.Form.NFD);
		assertThat(decomposed).isNotEqualTo(composed);
		long id = claimed(claim(KIM, this.kim, "feat/t11", "한글 폴더", 1, decomposed));

		assertThat(this.jdbc.queryForObject("SELECT path FROM work_claim_areas WHERE claim_id = ?", String.class, id))
			.isEqualTo(composed);
		assertThat(check(LEE, composed + "/a.md", "feat/t11-lee", 200).get("result").asString()).isEqualTo("taken");
		assertThat(check(LEE, decomposed + "/a.md", "feat/t11-lee", 200).get("result").asString()).isEqualTo("taken");
	}

	@Test
	void 경로_확인_주소는_토큰이_있어야_열리고_어긋난_경로를_거절한다() throws Exception {
		String body = "{\"path\":\"t9/server/a.ts\",\"branch\":\"feat/t9\"}";
		assertThat(this.mcp.postTo("/p/game/claims/check", null, body).statusCode()).isEqualTo(401);
		assertThat(this.mcp.postTo("/p/game/claims/check", "test-token-nobody", body).statusCode()).isEqualTo(401);
		assertThat(this.mcp.postTo("/p/demo/claims/check", LEE, body).statusCode()).isEqualTo(403);

		JsonNode bad = check(KIM, "../outside.ts", "feat/t9", 400);
		assertThat(bad.get("error").asString()).isEqualTo("invalid");
		assertThat(bad.get("message").asString()).contains("경로에 빈 칸, ., .. 이 끼어 있어요");
		assertThat(check(KIM, "t9/server/a.ts", "", 400).get("message").asString()).contains("브랜치 이름은 1~200자예요");
		HttpResponse<String> notJson = this.mcp.postTo("/p/game/claims/check", KIM, "path=t9");
		assertThat(notJson.statusCode()).isEqualTo(400);
		assertThat(this.mcp.errorBody(notJson).get("message").asString()).contains("JSON으로 path와 branch를 보낸다");
	}

	@Test
	void 다른_프로젝트의_표시와는_겹치지_않는다() throws Exception {
		String demo = this.mcp.openSession("demo", KIM);
		long inDemo = claimed(this.mcp.callTool("demo", KIM, demo, "claim_area",
				arguments("backend", "feat/t10", "데모의 작업", null, "t10/server/shared")));

		ToolResult inGame = claim(LEE, this.lee, "feat/t10", "게임의 작업", null, "t10/server/shared");

		assertThat(inGame.isError()).as(inGame.text()).isFalse();
		assertThat(claimed(inGame)).isNotEqualTo(inDemo);
		assertThat(check(LEE, "t10/server/shared/a.ts", "feat/t10", 200).get("result").asString()).isEqualTo("mine");
	}

	private ToolResult claim(String token, String session, String branch, String summary, Integer hours,
			String... areas) throws Exception {
		return this.mcp.callTool("game", token, session, "claim_area",
				arguments("backend", branch, summary, hours, areas));
	}

	private ToolResult rejected(String role, String branch, String summary, Integer hours, String... areas)
			throws Exception {
		ToolResult result = this.mcp.callTool("game", KIM, this.kim, "claim_area",
				arguments(role, branch, summary, hours, areas));
		assertThat(result.isError()).as(result.text()).isTrue();
		assertThat(result.text()).startsWith("거절: ");
		return result;
	}

	private static Map<String, Object> arguments(String role, String branch, String summary, Integer hours,
			String... areas) {
		Map<String, Object> arguments = new HashMap<>();
		arguments.put("agent_role", role);
		arguments.put("branch", branch);
		arguments.put("summary", summary);
		arguments.put("areas", List.of(areas));
		if (hours != null) {
			arguments.put("hours", hours);
		}
		return arguments;
	}

	private static Map<String, Object> log(String role, String summary, String changed, String branch) {
		Map<String, Object> arguments = new HashMap<>();
		arguments.put("agent_role", role);
		arguments.put("summary", summary);
		arguments.put("changed", changed);
		arguments.put("branch", branch);
		return arguments;
	}

	private JsonNode check(String token, String path, String branch, int status) throws Exception {
		HttpResponse<String> response = this.mcp.postTo("/p/game/claims/check", token,
				"{\"path\":\"" + path + "\",\"branch\":\"" + branch + "\"}");
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		return this.mcp.errorBody(response);
	}

	private void expire(long id) throws InterruptedException {
		Thread.sleep(5);
		this.jdbc.update("UPDATE work_claims SET expires_at = created_at + 1 WHERE id = ?", id);
	}

	private static long claimed(ToolResult result) {
		assertThat(result.isError()).as(result.text()).isFalse();
		Matcher matcher = CLAIM.matcher(result.text());
		assertThat(matcher.find()).as(result.text()).isTrue();
		return Long.parseLong(matcher.group(1));
	}

	private List<String> areas(long id) {
		return this.jdbc.queryForList("SELECT path FROM work_claim_areas WHERE claim_id = ? ORDER BY path",
				String.class, id);
	}

	private String status(long id) {
		return this.jdbc.queryForObject("SELECT status FROM work_claims WHERE id = ?", String.class, id);
	}

	private long count(String table) {
		return this.jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
	}

}
