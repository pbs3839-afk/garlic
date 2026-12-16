package garlic.settingwatch.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import garlic.McpTestClient;
import garlic.McpTestClient.ToolResult;
import garlic.TestDb;
import garlic.TestItems;
import garlic.TestTeam;
import garlic.common.github.GithubFailure;
import garlic.common.github.GithubRateLimit;
import garlic.login.controller.Browser;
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

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = { "garlic.login.fake=true",
		"garlic.auth.limit.max-failures=0", "garlic.tokens=kim:test-token-kim:w1|w2|w3|w4|w5|w6|w7|w8|w9|w10" })
class SettingWatchTest {

	private static final String KIM = "test-token-kim";

	private static final String NOTES = "https://github.com/acme/skill/releases/tag/v0.7.0";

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
	private SettingWatch watch;

	private McpTestClient mcp;

	@BeforeEach
	void 클라이언트를_만든다() {
		this.mcp = new McpTestClient(this.port);
	}

	@Test
	void 더_새_버전이면_도구와_브리프와_화면에_알린다() throws Exception {
		String session = project("w1");
		long id = setting("w1", session, "acme 스킬", "출처: https://github.com/acme/skill\n버전: 0.6.15");
		TestItems.approve(this.jdbc, id, "lead");
		CountingLookup lookup = newer("acme", "skill");

		this.watch.refresh(lookup);

		String text = list("w1", session, "backend");
		assertThat(text).contains("새 버전 있음: 0.6.15 → 0.7.0").contains("릴리스 노트: " + NOTES);
		assertThat(this.mcp.callTool("w1", KIM, session, "brief", Map.of("role", "backend")).text())
			.contains("세팅 새 버전 1건. list_settings로 본다.")
			.doesNotContain("github.com/acme/skill");
		assertThat(this.jdbc.queryForObject("SELECT outcome FROM setting_watches WHERE item_id=?", String.class, id))
			.isEqualTo(WatchOutcome.NEWER);

		int calls = lookup.calls.get();
		this.watch.refresh(lookup);
		assertThat(lookup.calls.get()).isEqualTo(calls);
	}

	@Test
	void 같은_버전이면_알리지_않는다() throws Exception {
		String session = project("w2");
		long id = setting("w2", session, "같은 스킬", "출처: https://github.com/acme/skill\n버전: 0.6.15");
		TestItems.approve(this.jdbc, id, "lead");
		CountingLookup lookup = new CountingLookup();
		lookup.releases.put("acme\nskill", new RemoteRelease("v0.6.15", NOTES));

		this.watch.refresh(lookup);

		assertThat(list("w2", session, "backend")).doesNotContain("새 버전 있음");
		assertThat(this.mcp.callTool("w2", KIM, session, "brief", Map.of("role", "backend")).text())
			.doesNotContain("세팅 새 버전");
		assertThat(this.jdbc.queryForObject("SELECT outcome FROM setting_watches WHERE item_id=?", String.class, id))
			.isEqualTo(WatchOutcome.CURRENT);
	}

	@Test
	void 같은_저장소는_한_번만_묻는다() throws Exception {
		String session = project("w3");
		long first = setting("w3", session, "스킬 하나", "출처: https://github.com/acme/skill\n버전: 0.6.15");
		long second = setting("w3", session, "스킬 둘", "출처: https://github.com/acme/skill\n버전: 0.6.15");
		TestItems.approve(this.jdbc, first, "lead");
		TestItems.approve(this.jdbc, second, "lead");
		CountingLookup lookup = newer("acme", "skill");

		this.watch.refresh(lookup);

		assertThat(lookup.asked.stream().filter(key -> key.equals("acme\nskill")).count()).isEqualTo(1);
		assertThat(list("w3", session, "backend")).contains("스킬 하나").contains("스킬 둘").contains("새 버전 있음: 0.6.15 → 0.7.0");
	}

	@Test
	void 호출_한도면_그_줄은_실패로_적지_않고_나머지는_묻지_않는다() throws Exception {
		String session = project("w4");
		long first = setting("w4", session, "앞 스킬", "출처: https://github.com/acme/one\n버전: 0.1.0");
		long second = setting("w4", session, "뒤 스킬", "출처: https://github.com/acme/two\n버전: 0.1.0");
		TestItems.approve(this.jdbc, first, "lead");
		TestItems.approve(this.jdbc, second, "lead");
		CountingLookup lookup = new CountingLookup();
		lookup.rateLimit = true;

		this.watch.refresh(lookup);

		assertThat(lookup.calls.get()).isEqualTo(1);
		assertThat(this.jdbc.queryForObject("SELECT outcome FROM setting_watches WHERE item_id=?", String.class, first))
			.isEqualTo(WatchOutcome.PENDING);
		assertThat(this.jdbc.queryForObject("SELECT outcome FROM setting_watches WHERE item_id=?", String.class, second))
			.isEqualTo(WatchOutcome.PENDING);
		assertThat(list("w4", session, "backend")).doesNotContain("새 버전 있음");
	}

	@Test
	void 토큰이_거절되면_실패로_적지_않고_나머지는_묻지_않으며_토큰을_고치면_바로_다시_묻는다() throws Exception {
		String session = project("w10");
		long first = setting("w10", session, "앞 스킬", "출처: https://github.com/acme/auth-one\n버전: 0.1.0");
		long second = setting("w10", session, "뒤 스킬", "출처: https://github.com/acme/auth-two\n버전: 0.1.0");
		TestItems.approve(this.jdbc, first, "lead");
		TestItems.approve(this.jdbc, second, "lead");
		AtomicInteger calls = new AtomicInteger();

		this.watch.refresh((owner, repo) -> {
			calls.incrementAndGet();
			throw new GithubFailure(401);
		});

		assertThat(calls.get()).isEqualTo(1);
		for (long id : new long[] { first, second }) {
			assertThat(this.jdbc.queryForObject("SELECT outcome FROM setting_watches WHERE item_id=?", String.class, id))
				.isEqualTo(WatchOutcome.PENDING);
		}

		CountingLookup fixed = newer("acme", "auth-one");
		fixed.releases.put("acme\nauth-two", new RemoteRelease("v0.7.0", NOTES));
		this.watch.refresh(fixed);
		assertThat(fixed.askedFor("acme", "auth-one")).isEqualTo(1);
		assertThat(this.jdbc.queryForObject("SELECT outcome FROM setting_watches WHERE item_id=?", String.class, first))
			.isEqualTo(WatchOutcome.NEWER);
	}

	@Test
	void 저장소를_읽지_못하면_고정_문장만_남긴다() {
		TestDb.newProject(this.dataSource, "wfail", "실패");
		long now = System.currentTimeMillis();
		this.jdbc.update("INSERT INTO items(project,title,kind,status,summary,body,author,via,approved_by,approved_at,"
				+ "created_at,updated_at,updated_by,updated_via) VALUES ('wfail','실패 스킬','setting','valid','요약',?,"
				+ "'kim','agent','lee',?,?,?,'lee','human')", "출처: https://github.com/acme/skill\n버전: 0.6.15", now, now,
				now);
		long id = this.jdbc.queryForObject("SELECT id FROM items WHERE project='wfail'", Long.class);
		this.jdbc.update("INSERT INTO item_roles(item_id, project, role) VALUES (?,'wfail','backend')", id);

		this.watch.refresh((owner, repo) -> {
			throw new GithubFailure(404);
		});

		assertThat(this.jdbc.queryForObject("SELECT outcome FROM setting_watches WHERE item_id=?", String.class, id))
			.isEqualTo(WatchOutcome.FAILED);
		assertThat(this.jdbc.queryForObject("SELECT detail FROM setting_watches WHERE item_id=?", String.class, id))
			.isEqualTo(WatchOutcome.FAILED_DETAIL);
	}

	@Test
	void 잠깐의_실패는_적지_않고_다음에_다시_묻는다() throws Exception {
		String session = project("w5");
		long id = setting("w5", session, "흔들리는 스킬", "출처: https://github.com/acme/shaky\n버전: 0.6.15");
		TestItems.approve(this.jdbc, id, "lead");
		this.watch.refresh(newer("acme", "shaky"));
		this.jdbc.update("UPDATE setting_watches SET checked_at = 1 WHERE item_id = ?", id);

		for (int status : new int[] { 0, 502 }) {
			this.watch.refresh((owner, repo) -> {
				throw new GithubFailure(status);
			});

			assertThat(this.jdbc.queryForMap("SELECT outcome, latest, checked_at FROM setting_watches WHERE item_id=?", id))
				.containsEntry("outcome", WatchOutcome.NEWER)
				.containsEntry("latest", "v0.7.0")
				.containsEntry("checked_at", 1L);
		}
		assertThat(list("w5", session, "backend")).contains("새 버전 있음: 0.6.15 → 0.7.0");
	}

	@Test
	void 받은_태그가_64자를_넘어도_멈추지_않고_다음_줄을_확인한다() throws Exception {
		String session = project("w6");
		long longTag = setting("w6", session, "긴 태그 스킬", "출처: https://github.com/acme/aaa-long\n버전: 0.1.0");
		long normal = setting("w6", session, "보통 스킬", "출처: https://github.com/acme/zzz-normal\n버전: 0.1.0");
		TestItems.approve(this.jdbc, longTag, "lead");
		TestItems.approve(this.jdbc, normal, "lead");
		CountingLookup lookup = new CountingLookup();
		lookup.releases.put("acme\naaa-long", new RemoteRelease("v1.0.0-" + "a".repeat(80), NOTES));
		lookup.releases.put("acme\nzzz-normal", new RemoteRelease("v0.2.0", NOTES));

		this.watch.refresh(lookup);

		assertThat(this.jdbc.queryForMap("SELECT outcome, latest FROM setting_watches WHERE item_id=?", longTag))
			.containsEntry("outcome", WatchOutcome.UNKNOWN)
			.containsEntry("latest", null);
		assertThat(this.jdbc.queryForObject("SELECT outcome FROM setting_watches WHERE item_id=?", String.class, normal))
			.isEqualTo(WatchOutcome.NEWER);
	}

	@Test
	void 닫은_프로젝트의_세팅은_묻지_않고_핀을_바꾸면_다시_묻는다() throws Exception {
		String session = project("w7");
		long id = setting("w7", session, "바뀌는 스킬", "출처: https://github.com/acme/moving\n버전: 0.6.15");
		TestItems.approve(this.jdbc, id, "lead");
		CountingLookup lookup = newer("acme", "moving");
		this.watch.refresh(lookup);
		assertThat(lookup.askedFor("acme", "moving")).isEqualTo(1);

		this.jdbc.update("UPDATE items SET body = ? WHERE id = ?", "출처: https://github.com/acme/moving\n버전: 0.7.0", id);
		this.watch.refresh(lookup);
		assertThat(lookup.askedFor("acme", "moving")).isEqualTo(2);
		assertThat(this.jdbc.queryForObject("SELECT outcome FROM setting_watches WHERE item_id=?", String.class, id))
			.isEqualTo(WatchOutcome.CURRENT);

		this.jdbc.update("UPDATE items SET body = '출처를 지웠다.' WHERE id = ?", id);
		this.watch.refresh(lookup);
		assertThat(this.jdbc.queryForObject("SELECT outcome FROM setting_watches WHERE item_id=?", String.class, id))
			.isEqualTo(WatchOutcome.IGNORED);

		this.jdbc.update("UPDATE items SET body = ? WHERE id = ?", "출처: https://github.com/acme/moving\n버전: 0.6.15", id);
		this.jdbc.update("UPDATE projects SET closed_by = 'kim', closed_at = 1 WHERE `key` = 'w7'");
		this.watch.refresh(lookup);
		assertThat(lookup.askedFor("acme", "moving")).isEqualTo(2);
		assertThat(this.jdbc.queryForObject("SELECT outcome FROM setting_watches WHERE item_id=?", String.class, id))
			.isEqualTo(WatchOutcome.IGNORED);
	}

	@Test
	void 퍼센트가_든_본문이_있어도_다른_세팅은_확인한다() throws Exception {
		String session = project("w8");
		long bad = setting("w8", session, "퍼센트 스킬", "https://github.com/acme/pct/releases/tag/v1%25zz");
		long good = setting("w8", session, "멀쩡한 스킬", "출처: https://github.com/acme/fine\n버전: 0.6.15");
		TestItems.approve(this.jdbc, bad, "lead");
		TestItems.approve(this.jdbc, good, "lead");

		this.watch.refresh(newer("acme", "fine"));

		assertThat(this.jdbc.queryForObject("SELECT outcome FROM setting_watches WHERE item_id=?", String.class, good))
			.isEqualTo(WatchOutcome.NEWER);
	}

	@Test
	void 화면은_새_버전만_주고_자리가_없으면_거절한다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "whttp");
		Map<String, Object> body = new HashMap<>();
		body.put("kind", "setting");
		body.put("title", "화면 스킬");
		body.put("summary", "화면에서 보는 세팅.");
		body.put("body", "출처: https://github.com/acme/skill\n버전: 0.6.15");
		body.put("roles", java.util.List.of("common"));
		JsonNode created = ok(team.kim().post("/api/projects/whttp/items", body));
		long id = created.get("id").asLong();
		JsonNode detail = ok(team.han().get("/api/projects/whttp/items/" + id));
		ok(team.han().post("/api/projects/whttp/items/" + id + "/approve", Map.of("updatedAt", detail.get("updatedAt").asLong())));
		this.watch.refresh(newer("acme", "skill"));

		JsonNode versions = ok(team.kim().get("/api/projects/whttp/setting-versions"));
		assertThat(versions.get("items")).hasSize(1);
		assertThat(versions.get("items").get(0).get("itemId").asLong()).isEqualTo(id);
		assertThat(versions.get("items").get(0).get("pinned").asString()).isEqualTo("0.6.15");
		assertThat(versions.get("items").get(0).get("latest").asString()).isEqualTo("0.7.0");
		assertThat(versions.get("items").get(0).get("notesUrl").asString()).isEqualTo(NOTES);

		Browser outsider = TestTeam.signedIn(this.port, "out@garlic.test");
		HttpResponse<String> denied = outsider.get("/api/projects/whttp/setting-versions");
		assertThat(denied.statusCode()).isEqualTo(404);
	}

	private static CountingLookup newer(String owner, String repo) {
		CountingLookup lookup = new CountingLookup();
		lookup.releases.put(owner + "\n" + repo, new RemoteRelease("v0.7.0", NOTES));
		return lookup;
	}

	private String project(String key) throws Exception {
		if (this.jdbc.queryForObject("SELECT count(*) FROM projects WHERE `key` = ?", Long.class, key) == 0) {
			TestDb.newProject(this.dataSource, key, "시험 프로젝트 " + key);
		}
		return this.mcp.openSession(key, KIM);
	}

	private long setting(String project, String session, String title, String body) throws Exception {
		Map<String, Object> arguments = TestItems.item(title, "setting", "시험용 요약.", "backend");
		arguments.put("body", body);
		return TestItems.added(this.mcp.callTool(project, KIM, session, "add_item", arguments));
	}

	private String list(String project, String session, String role) throws Exception {
		ToolResult result = this.mcp.callTool(project, KIM, session, "list_settings", Map.of("role", role));
		assertThat(result.isError()).as(result.text()).isFalse();
		return result.text();
	}

	private JsonNode ok(HttpResponse<String> response) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return new Browser(this.port).json(response);
	}

	private static final class CountingLookup implements ReleaseLookup {

		private final Map<String, RemoteRelease> releases = new HashMap<>();

		private final List<String> asked = new java.util.ArrayList<>();

		private final AtomicInteger calls = new AtomicInteger();

		private boolean rateLimit;

		private long askedFor(String owner, String repo) {
			return this.asked.stream().filter(key -> key.equals(owner + "\n" + repo)).count();
		}

		@Override
		public RemoteRelease latest(String owner, String repo) {
			this.asked.add(owner + "\n" + repo);
			this.calls.incrementAndGet();
			if (this.rateLimit) {
				throw new GithubRateLimit();
			}
			RemoteRelease found = this.releases.get(owner + "\n" + repo);
			if (found == null) {
				throw new GithubFailure(404);
			}
			return found;
		}

	}

}
