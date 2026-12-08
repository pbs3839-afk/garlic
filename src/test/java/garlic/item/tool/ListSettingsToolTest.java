package garlic.item.tool;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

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
		properties = "garlic.tokens=kim:test-token-kim:s1|s2|s3|s4|s5|s6")
class ListSettingsToolTest {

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
	void 클라이언트를_만든다() {
		this.mcp = new McpTestClient(this.port);
	}

	@Test
	void 도구_목록에_나오고_읽기_전용이며_입력은_역할_하나다() throws Exception {
		String session = project("s1");

		JsonNode tool = null;
		for (JsonNode each : this.mcp.listTools("s1", KIM, session)) {
			if ("list_settings".equals(each.get("name").asString())) {
				tool = each;
			}
		}

		assertThat(tool).isNotNull();
		assertThat(tool.get("annotations").get("readOnlyHint").asBoolean()).isTrue();
		assertThat(tool.get("inputSchema").get("properties").propertyNames()).containsExactly("role");
		assertThat(tool.get("inputSchema").get("required")).hasSize(1);
	}

	@Test
	void 세팅이_없으면_없다고_하고_제안하는_방법을_알려_준다() throws Exception {
		String session = project("s1");

		ToolResult result = list("s1", session, "backend");

		assertThat(result.isError()).as(result.text()).isFalse();
		assertThat(result.text()).startsWith("AI 세팅 0건 (프로젝트: s1, 역할: backend)")
			.contains("없음. 이 역할이 쓰기로 승인된 세팅이 아직 없다.")
			.doesNotContain("승인 전")
			.contains("새 세팅은 add_item으로 제안한다. kind에 적을 값: setting. 본문에 출처와 고정한 버전을 적는다.");
	}

	@Test
	void 사람이_승인한_세팅만_본문까지_주고_승인_전의_것은_제목과_요약만_준다() throws Exception {
		String session = project("s2");
		long approved = setting("s2", session, "team-writing 스킬", "문서와 기록은 이 스킬을 따라 쓴다.",
				"출처: .claude/skills/team-writing\n버전: 저장소의 main", "common");
		TestItems.approve(this.jdbc, approved, "lead");
		long mine = setting("s2", session, "spring-boot 스킬", "Spring Boot 코드를 쓸 때 쓴다.",
				"출처: https://example.com/skills/spring-boot\n버전: v1.2.0", "backend", "qa");
		TestItems.approve(this.jdbc, mine, "lead");
		long waiting = setting("s2", session, "sql-review 스킬", "SQL을 검토할 때 쓴다.", "출처: 아직 모름", "backend");
		long other = setting("s2", session, "figma 스킬", "화면을 그릴 때 쓴다.", "출처: 디자인 팀", "design");
		TestItems.approve(this.jdbc, other, "lead");
		long retired = setting("s2", session, "옛 스킬", "이제 쓰지 않는다.", "출처: 없음", "backend");
		TestItems.approve(this.jdbc, retired, "lead");
		this.jdbc.update("UPDATE items SET status='retired', updated_at=updated_at+1, updated_by='lead', "
				+ "updated_via='human' WHERE id=?", retired);

		String text = list("s2", session, "backend").text();

		assertThat(text).startsWith("AI 세팅 2건 (프로젝트: s2, 역할: backend)");
		assertThat(text).contains("세팅(#" + mine + ") | spring-boot 스킬 | 역할: backend, qa\n"
				+ "  요약: Spring Boot 코드를 쓸 때 쓴다.\n"
				+ "  본문:\n    출처: https://example.com/skills/spring-boot\n    버전: v1.2.0");
		assertThat(text).contains("세팅(#" + approved + ") | team-writing 스킬 | 역할: common");
		assertThat(text.indexOf("spring-boot 스킬")).isLessThan(text.indexOf("team-writing 스킬"));
		assertThat(text).contains("승인 전 1건. 아직 쓰지 않는다.")
			.contains("#" + waiting + " | setting | sql-review 스킬 | SQL을 검토할 때 쓴다.")
			.doesNotContain("아직 모름");
		assertThat(text.indexOf("team-writing 스킬")).isLessThan(text.indexOf("승인 전 1건"));
		assertThat(text).doesNotContain("figma 스킬").doesNotContain("옛 스킬");

		String design = list("s2", session, "design").text();
		assertThat(design).startsWith("AI 세팅 2건").contains("figma 스킬").contains("team-writing 스킬")
			.doesNotContain("spring-boot 스킬")
			.doesNotContain("승인 전");
	}

	@Test
	void 없는_역할은_거절하고_고를_수_있는_역할을_알려_준다() throws Exception {
		String session = project("s3");

		ToolResult result = list("s3", session, "devops");

		assertThat(result.isError()).isTrue();
		assertThat(result.text()).startsWith("거절: 이 프로젝트에 없는 역할이에요(devops).").contains("backend");
	}

	@Test
	void 본문이_길면_천_자까지만_싣고_get_item으로_보라고_한다() throws Exception {
		String session = project("s4");
		long id = setting("s4", session, "긴 스킬", "본문이 긴 세팅.", "출처: 어딘가\n" + "가".repeat(1200) + "끝", "backend");
		TestItems.approve(this.jdbc, id, "lead");

		String text = list("s4", session, "backend").text();

		assertThat(text).contains("    출처: 어딘가")
			.contains("(본문이 길어 1000자까지만 실었다. 나머지는 get_item으로 본다.)")
			.doesNotContain("끝");
	}

	@Test
	void 어느_종류가_세팅인지는_프로젝트의_값으로_정하고_승인자가_없는_것은_승인_전으로_준다() throws Exception {
		String session = project("s5");
		long now = System.currentTimeMillis();
		this.jdbc.update("UPDATE kinds SET is_setting=1, updated_by='lead', updated_at=? WHERE project='s5' AND `key`='term'",
				now);
		this.jdbc.update("UPDATE kinds SET active=0, updated_by='lead', updated_at=? WHERE project='s5' AND `key`='setting'",
				now);
		long term = TestItems.added(this.mcp.callTool("s5", KIM, session, "add_item",
				TestItems.item("용어로 넣은 스킬", "term", "승인 없이 들어온 세팅.", "backend")));

		String text = list("s5", session, "backend").text();

		assertThat(text).startsWith("AI 세팅 0건")
			.contains("승인 전 1건. 아직 쓰지 않는다.")
			.contains("#" + term + " | term | 용어로 넣은 스킬")
			.contains("kind에 적을 값: term.");

		TestItems.approve(this.jdbc, term, "lead");
		assertThat(list("s5", session, "backend").text()).startsWith("AI 세팅 1건")
			.contains("세팅(#" + term + ") | 용어로 넣은 스킬 | 역할: backend")
			.doesNotContain("승인 전");

		this.jdbc.update("UPDATE kinds SET active=0, updated_by='lead', updated_at=? WHERE project='s5' AND `key`='term'",
				now + 1);
		assertThat(list("s5", session, "backend").text()).startsWith("AI 세팅 1건")
			.contains("이 프로젝트에는 지금 AI 세팅을 받는 종류가 없다.");
	}

	@Test
	void 세팅은_brief에_싣지_않고_다른_프로젝트의_세팅은_보이지_않는다() throws Exception {
		String session = project("s6");
		String s1 = project("s1");
		long approved = setting("s6", session, "s6의 승인된 스킬", "승인된 세팅.", "출처: 저장소", "backend");
		TestItems.approve(this.jdbc, approved, "lead");
		setting("s6", session, "s6의 기다리는 스킬", "기다리는 세팅.", "출처: 저장소", "backend");
		long rule = TestItems.added(this.mcp.callTool("s6", KIM, session, "add_item",
				TestItems.item("커밋 메시지는 한국어로 쓴다", "rule", "시험용 요약.", "backend")));
		TestItems.approve(this.jdbc, rule, "lead");

		String brief = this.mcp.callTool("s6", KIM, session, "brief", Map.of("role", "backend")).text();

		assertThat(brief).contains("## 지켜야 할 것 (1건)")
			.contains("커밋 메시지는 한국어로 쓴다")
			.contains("## 확정 전 항목 (0건)")
			.doesNotContain("s6의 승인된 스킬")
			.doesNotContain("s6의 기다리는 스킬");
		assertThat(list("s6", session, "backend").text()).startsWith("AI 세팅 1건").contains("승인 전 1건");
		assertThat(list("s1", s1, "backend").text()).doesNotContain("s6의 승인된 스킬")
			.doesNotContain("s6의 기다리는 스킬");
	}

	private String project(String key) throws Exception {
		if (this.jdbc.queryForObject("SELECT count(*) FROM projects WHERE `key` = ?", Long.class, key) == 0) {
			TestDb.newProject(this.dataSource, key, "시험 프로젝트 " + key);
		}
		return this.mcp.openSession(key, KIM);
	}

	private ToolResult list(String project, String session, String role) throws Exception {
		return this.mcp.callTool(project, KIM, session, "list_settings", Map.of("role", role));
	}

	private long setting(String project, String session, String title, String summary, String body, String... roles)
			throws Exception {
		Map<String, Object> arguments = TestItems.item(title, "setting", summary, roles);
		arguments.put("body", body);
		return TestItems.added(this.mcp.callTool(project, KIM, session, "add_item", arguments));
	}

}
