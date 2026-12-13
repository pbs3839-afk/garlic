package garlic.project.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import garlic.TestDb;
import garlic.login.controller.Browser;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = { "garlic.login.fake=true", "garlic.auth.limit.max-failures=0" })
class ProjectSettingsControllerTest {

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Value("${local.server.port}")
	private int port;

	private final JsonMapper json = JsonMapper.builder().build();

	private Browser signedIn(String email) throws Exception {
		Browser b = new Browser(this.port);
		HttpResponse<String> done = b.login(email);
		assertThat(done.statusCode()).as(done.body()).isEqualTo(302);
		return b;
	}

	private JsonNode create(Browser owner, String key) throws Exception {
		HttpResponse<String> made = owner.post("/api/projects", Map.of("key", key, "label", key + " 프로젝트"));
		assertThat(made.statusCode()).as(made.body()).isEqualTo(200);
		return owner.json(owner.get("/api/projects/" + key));
	}

	private Browser member(Browser owner, String key, String email, String role) throws Exception {
		HttpResponse<String> sent = owner.post("/api/projects/" + key + "/invites", Map.of("email", email, "role", role));
		assertThat(sent.statusCode()).as(sent.body()).isEqualTo(200);
		Browser b = new Browser(this.port);
		b.get(Browser.path(owner.json(sent).get("inviteUrl").asString()));
		b.login(email, email.substring(0, email.indexOf('@')), true, "/invite");
		HttpResponse<String> accepted = b.post("/api/invite/accept", null);
		assertThat(accepted.statusCode()).as(accepted.body()).isEqualTo(200);
		return b;
	}

	@SuppressWarnings("unchecked")
	private Map<String, Object> edit(JsonNode project, Consumer<Map<String, Object>> change) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("label", project.get("label").asString());
		body.put("roles", new ArrayList<>(this.json.convertValue(project.get("roles"), List.class)));
		body.put("kinds", new ArrayList<>(this.json.convertValue(project.get("kinds"), List.class)));
		body.put("updatedAt", project.get("updatedAt").asLong());
		change.accept(body);
		return body;
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> row(Map<String, Object> body, String list, String key) {
		return ((List<Map<String, Object>>) body.get(list)).stream()
			.filter(r -> key.equals(r.get("key")))
			.findFirst()
			.orElseThrow();
	}

	@SuppressWarnings("unchecked")
	private static void add(Map<String, Object> body, String list, Map<String, Object> row) {
		((List<Map<String, Object>>) body.get(list)).add(row);
	}

	private static JsonNode find(JsonNode rows, String key) {
		for (JsonNode row : rows) {
			if (key.equals(row.get("key").asString())) {
				return row;
			}
		}
		throw new AssertionError("없는 키: " + key);
	}

	private String error(HttpResponse<String> response, int status) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		JsonNode body = new Browser(this.port).json(response);
		assertThat(body.get("message").asString()).isNotBlank();
		return body.get("error").asString();
	}

	private List<String> history(Browser b, String key) throws Exception {
		HttpResponse<String> got = b.get("/api/projects/" + key + "/history");
		assertThat(got.statusCode()).as(got.body()).isEqualTo(200);
		List<String> lines = new ArrayList<>();
		for (JsonNode line : b.json(got)) {
			assertThat(line.get("by").asString()).isEqualTo("boss");
			assertThat(line.get("at").asLong()).isPositive();
			lines.add(line.get("what").asString());
		}
		return lines;
	}

	@Test
	void 주인만_GitHub_웹훅_비밀값을_보고_새로_만들고_끄며_이력에는_값이_남지_않는다() throws Exception {
		Browser owner = signedIn("hook-owner@garlic.test");
		create(owner, "hooked");
		Browser member = member(owner, "hooked", "hook-member@garlic.test", "member");

		JsonNode first = owner.json(owner.get("/api/projects/hooked/github-webhook"));
		assertThat(first.get("url").asString()).endsWith("/hooks/github/hooked");
		assertThat(first.get("secret").isNull()).isTrue();

		HttpResponse<String> made = owner.post("/api/projects/hooked/github-webhook", null);
		assertThat(made.statusCode()).as(made.body()).isEqualTo(200);
		String secret = owner.json(made).get("secret").asString();
		assertThat(secret).hasSize(64);
		assertThat(owner.json(owner.get("/api/projects/hooked/github-webhook")).get("secret").asString()).isEqualTo(secret);

		assertThat(member.get("/api/projects/hooked/github-webhook").statusCode()).isEqualTo(403);
		assertThat(member.post("/api/projects/hooked/github-webhook", null).statusCode()).isEqualTo(403);

		HttpResponse<String> off = owner.post("/api/projects/hooked/github-webhook/off", null);
		assertThat(owner.json(off).get("secret").isNull()).isTrue();

		String history = owner.get("/api/projects/hooked/history").body();
		assertThat(history).contains("GitHub 웹훅 비밀값 새로 만듦").contains("GitHub 웹훅 끔").doesNotContain(secret);
	}

	@Test
	void 주인은_이름_파트_분류를_바꾸고_바뀐_기록이_남는다() throws Exception {
		Browser boss = signedIn("boss@garlic.test");
		JsonNode before = create(boss, "set1");
		assertThat(history(boss, "set1")).as("만들 때 복사한 줄은 바뀐 것이 아니다").isEmpty();
		assertThat(before.get("updatedAt").asLong()).isGreaterThanOrEqualTo(before.get("createdAt").asLong());

		HttpResponse<String> saved = boss.patch("/api/projects/set1", edit(before, body -> {
			body.put("label", "  새 이름  ");
			row(body, "roles", "backend").put("label", "서버");
			row(body, "roles", "backend").put("suggestSkills", true);
			row(body, "roles", "qa").put("forAll", true);
			row(body, "roles", "docs").put("active", false);
			add(body, "roles", Map.of("key", "security", "label", "보안", "forAll", false, "active", true,
					"suggestSkills", false));
			row(body, "kinds", "decision").put("needsReason", false);
			row(body, "kinds", "term").put("needsApproval", true);
			add(body, "kinds", Map.of("key", "api_contract", "label", "API 약속", "needsApproval", true,
					"needsReason", false, "active", true));
		}));
		assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
		JsonNode after = boss.json(saved);
		assertThat(after.get("label").asString()).isEqualTo("새 이름");
		assertThat(after.get("updatedAt").asLong()).isGreaterThan(before.get("updatedAt").asLong());
		assertThat(find(after.get("roles"), "backend").get("label").asString()).isEqualTo("서버");
		assertThat(find(after.get("roles"), "backend").get("suggestSkills").asBoolean()).isTrue();
		assertThat(find(after.get("roles"), "qa").get("suggestSkills").asBoolean()).as("기본은 꺼짐").isFalse();
		assertThat(find(after.get("roles"), "qa").get("forAll").asBoolean()).isTrue();
		assertThat(find(after.get("roles"), "docs").get("active").asBoolean()).isFalse();
		assertThat(find(after.get("roles"), "security").get("label").asString()).isEqualTo("보안");
		assertThat(find(after.get("kinds"), "decision").get("needsReason").asBoolean()).isFalse();
		assertThat(find(after.get("kinds"), "term").get("needsApproval").asBoolean()).isTrue();
		assertThat(find(after.get("kinds"), "api_contract").get("needsApproval").asBoolean()).isTrue();
		assertThat(find(after.get("kinds"), "setting").get("active").asBoolean()).isTrue();
		assertThat(boss.json(boss.get("/api/projects/set1")).get("updatedAt").asLong())
			.isEqualTo(after.get("updatedAt").asLong());

		assertThat(history(boss, "set1")).containsExactlyInAnyOrder(
				"프로젝트 이름 바꿈: \"set1 프로젝트\" → \"새 이름\"",
				"파트 \"서버\"(backend): 이름 \"백엔드\" → \"서버\", 스킬 추천 켜짐",
				"파트 \"QA\"(qa): 모두에게 보임 켜짐",
				"파트 \"문서\"(docs): 사용 꺼짐",
				"파트 더함: \"보안\"(security)",
				"분류 \"결정\"(decision): 이유 필요 꺼짐",
				"분류 \"용어\"(term): 사람 승인 필요 켜짐",
				"분류 더함: \"API 약속\"(api_contract)");
	}

	@Test
	void 바꾼_것이_없으면_아무것도_쓰지_않는다() throws Exception {
		Browser boss = signedIn("boss@garlic.test");
		JsonNode before = create(boss, "set2");
		HttpResponse<String> saved = boss.patch("/api/projects/set2", edit(before, body -> {
		}));
		assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
		assertThat(boss.json(saved).get("updatedAt").asLong()).isEqualTo(before.get("updatedAt").asLong());
		assertThat(history(boss, "set2")).isEmpty();
	}

	@Test
	void 읽은_뒤에_다른_사람이_바꿨으면_늦은_쪽은_409로_거절한다() throws Exception {
		Browser boss = signedIn("boss@garlic.test");
		JsonNode read = create(boss, "set3");
		HttpResponse<String> first = boss.patch("/api/projects/set3", edit(read, body -> body.put("label", "먼저")));
		assertThat(first.statusCode()).as(first.body()).isEqualTo(200);
		assertThat(error(boss.patch("/api/projects/set3", edit(read, body -> row(body, "roles", "qa").put("active", false))),
				409)).isEqualTo("changed");
		JsonNode now = boss.json(boss.get("/api/projects/set3"));
		assertThat(now.get("label").asString()).isEqualTo("먼저");
		assertThat(find(now.get("roles"), "qa").get("active").asBoolean()).isTrue();

		JsonNode a = boss.json(boss.patch("/api/projects/set3", edit(now, body -> body.put("label", "둘째"))));
		JsonNode b = boss.json(boss.patch("/api/projects/set3", edit(a, body -> body.put("label", "셋째"))));
		assertThat(b.get("updatedAt").asLong()).isGreaterThan(a.get("updatedAt").asLong());
		assertThat(error(boss.patch("/api/projects/set3", edit(a, body -> body.put("label", "넷째"))), 409))
			.isEqualTo("changed");
	}

	@Test
	void 승인자와_팀원은_바꾸지_못하고_기록은_본다() throws Exception {
		Browser boss = signedIn("boss@garlic.test");
		JsonNode read = create(boss, "set4");
		Browser lee = member(boss, "set4", "lee@garlic.test", "approver");
		Browser kim = member(boss, "set4", "kim@garlic.test", "member");
		for (Browser b : List.of(lee, kim)) {
			assertThat(error(b.patch("/api/projects/set4", edit(read, body -> body.put("label", "몰래"))), 403))
				.isEqualTo("owner_only");
			assertThat(b.get("/api/projects/set4/history").statusCode()).isEqualTo(200);
		}
		Browser stranger = signedIn("boss2@garlic.test");
		assertThat(error(stranger.patch("/api/projects/set4", edit(read, body -> body.put("label", "몰래"))), 404))
			.isEqualTo("not_found");
		assertThat(stranger.get("/api/projects/set4/history").statusCode()).isEqualTo(404);
		assertThat(boss.json(boss.get("/api/projects/set4")).get("label").asString()).isEqualTo("set4 프로젝트");
	}

	@Test
	void CSRF_헤더가_없으면_바꾸지_않는다() throws Exception {
		Browser boss = signedIn("boss@garlic.test");
		JsonNode read = create(boss, "set5");
		String csrf = boss.csrf;
		boss.csrf = null;
		assertThat(boss.patch("/api/projects/set5", edit(read, body -> body.put("label", "몰래"))).statusCode())
			.isEqualTo(403);
		boss.csrf = csrf;
		assertThat(boss.json(boss.get("/api/projects/set5")).get("label").asString()).isEqualTo("set5 프로젝트");
	}

	@Test
	@SuppressWarnings("unchecked")
	void 틀린_값은_400으로_거절하고_아무것도_바꾸지_않는다() throws Exception {
		Browser boss = signedIn("boss@garlic.test");
		JsonNode read = create(boss, "set6");
		List<Consumer<Map<String, Object>>> wrong = List.of(
				body -> body.put("label", " "),
				body -> body.put("label", "가".repeat(201)),
				body -> body.put("label", "garlic_m_abcdefghijklmnopqrstuvwxyz0123456789"),
				body -> body.remove("updatedAt"),
				body -> ((List<Map<String, Object>>) body.get("roles")).removeIf(r -> "qa".equals(r.get("key"))),
				body -> ((List<Map<String, Object>>) body.get("kinds")).removeIf(r -> "term".equals(r.get("key"))),
				body -> add(body, "roles", Map.of("key", "Bad-Key", "label", "x", "forAll", false, "active", true,
						"suggestSkills", false)),
				body -> add(body, "roles", Map.of("key", "qa", "label", "또", "forAll", false, "active", true,
						"suggestSkills", false)),
				body -> row(body, "roles", "qa").remove("suggestSkills"),
				body -> row(body, "roles", "qa").put("label", ""),
				body -> row(body, "kinds", "rule").remove("needsReason"),
				body -> ((List<Map<String, Object>>) body.get("roles")).forEach(r -> r.put("active", false)),
				body -> ((List<Map<String, Object>>) body.get("kinds")).forEach(r -> r.put("active", false)),
				body -> body.put("kinds", List.of()));
		for (Consumer<Map<String, Object>> change : wrong) {
			assertThat(error(boss.patch("/api/projects/set6", edit(read, change)), 400)).isEqualTo("invalid");
		}
		assertThat(history(boss, "set6")).isEmpty();
		assertThat(boss.json(boss.get("/api/projects/set6")).get("updatedAt").asLong())
			.isEqualTo(read.get("updatedAt").asLong());
	}

	@Test
	void 주인은_저장소와_파트_경로를_저장하고_다른_설정을_저장해도_남는다() throws Exception {
		Browser boss = signedIn("boss@garlic.test");
		JsonNode before = create(boss, "set7");
		assertThat(before.get("repos")).isEmpty();
		assertThat(before.get("partPaths")).isEmpty();

		HttpResponse<String> saved = boss.patch("/api/projects/set7", edit(before, body -> {
			body.put("repos", List.of(" github.com/team/game ", "git@github.com:team/web.git"));
			body.put("partPaths", List.of(Map.of("path", "web/", "role", "frontend"),
					Map.of("path", "github.com/team/game", "role", "backend")));
		}));
		assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
		JsonNode after = boss.json(saved);
		assertThat(after.get("repos").toString()).isEqualTo("[\"github.com/team/game\",\"git@github.com:team/web.git\"]");
		assertThat(after.get("partPaths").get(0).get("path").asString()).isEqualTo("web/");
		assertThat(after.get("partPaths").get(0).get("role").asString()).isEqualTo("frontend");
		assertThat(after.get("partPaths").get(1).get("role").asString()).isEqualTo("backend");

		JsonNode renamed = boss.json(boss.patch("/api/projects/set7", edit(after, body -> body.put("label", "새 이름"))));
		assertThat(renamed.get("repos").size()).isEqualTo(2);
		assertThat(renamed.get("partPaths").size()).isEqualTo(2);

		JsonNode cleared = boss.json(boss.patch("/api/projects/set7", edit(renamed, body -> {
			body.put("repos", List.of());
			body.put("partPaths", List.of());
		})));
		assertThat(cleared.get("repos")).isEmpty();
		assertThat(cleared.get("partPaths")).isEmpty();

		assertThat(history(boss, "set7")).containsExactlyInAnyOrder("저장소와 파트 경로 바꿈",
				"프로젝트 이름 바꿈: \"set7 프로젝트\" → \"새 이름\"", "저장소와 파트 경로 바꿈");
	}

	@Test
	@SuppressWarnings("unchecked")
	void 틀린_저장소와_파트_경로는_400으로_거절한다() throws Exception {
		Browser boss = signedIn("boss@garlic.test");
		JsonNode read = create(boss, "set8");
		List<String> eleven = new ArrayList<>();
		for (int i = 0; i < 11; i++) {
			eleven.add("github.com/team/r" + i);
		}
		List<Consumer<Map<String, Object>>> wrong = List.of(
				body -> body.put("repos", eleven),
				body -> body.put("repos", List.of("github.com/team/game", "github.com/team/game")),
				body -> body.put("repos", List.of("두 낱말")),
				body -> body.put("repos", List.of(" ")),
				body -> body.put("partPaths", List.of(Map.of("path", "web/", "role", "nobody"))),
				body -> body.put("partPaths", List.of(Map.of("path", "web/", "role", ""))),
				body -> body.put("partPaths", List.of(Map.of("path", "web/", "role", "frontend"),
						Map.of("path", "web/", "role", "backend"))),
				body -> body.put("partPaths", List.of(Map.of("path", "x".repeat(201), "role", "backend"))),
				body -> body.put("repos", List.of("https://x-access-token:secret-value@github.com/team/game.git")),
				body -> body.put("repos", List.of("github.com/team/ghp_" + "a".repeat(36))),
				body -> {
					row(body, "roles", "docs").put("active", false);
					body.put("partPaths", List.of(Map.of("path", "docs/", "role", "docs")));
				});
		for (Consumer<Map<String, Object>> change : wrong) {
			assertThat(error(boss.patch("/api/projects/set8", edit(read, change)), 400)).isEqualTo("invalid");
		}
		assertThat(history(boss, "set8")).isEmpty();
		assertThat(boss.json(boss.get("/api/projects/set8")).get("repos")).isEmpty();
	}

}
