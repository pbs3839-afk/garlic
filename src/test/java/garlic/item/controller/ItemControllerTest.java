package garlic.item.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import garlic.TestDb;
import garlic.TestTeam;
import garlic.brief.repository.BriefRepository;
import garlic.item.dto.ItemLineDto;
import garlic.item.repository.ItemRepository;
import garlic.login.controller.Browser;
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
		properties = { "garlic.login.fake=true", "garlic.auth.limit.max-failures=0" })
class ItemControllerTest {

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private BriefRepository briefs;

	@Test
	void 항목_상태의_JSON과_DB_값은_valid_review_retired다() throws Exception {
		TestTeam team = team("hstatus");
		String key = "hstatus";

		JsonNode createdValid = ok(team.kim().post(items(key), item("term", "상태 고정 용어", "요약", List.of("common"))));
		long validId = createdValid.get("id").asLong();
		assertStatus(team.kim(), key, createdValid, validId, "valid");
		assertThat(listedStatus(team.kim(), key, "valid", validId)).isEqualTo("valid");

		Map<String, Object> decision = item("decision", "상태 고정 결정", "요약", List.of("common"));
		decision.put("reason", "상태 값을 고정한다.");
		JsonNode createdReview = ok(team.kim().post(items(key), decision));
		long reviewId = createdReview.get("id").asLong();
		assertStatus(team.kim(), key, createdReview, reviewId, "review");
		assertThat(listedStatus(team.kim(), key, "review", reviewId)).isEqualTo("review");

		JsonNode approved = ok(team.han().post(items(key) + "/" + reviewId + "/approve",
				at(detail(team.han(), key, reviewId))));
		assertThat(approved.get("status").asString()).isEqualTo("valid");
		assertStatus(team.kim(), key, detail(team.kim(), key, reviewId), reviewId, "valid");

		JsonNode createdReject = ok(team.kim().post(items(key), item("rule", "상태 고정 규칙", "요약", List.of("common"))));
		long rejectId = createdReject.get("id").asLong();
		assertStatus(team.kim(), key, createdReject, rejectId, "review");
		JsonNode rejected = ok(team.han().post(items(key) + "/" + rejectId + "/reject",
				at(detail(team.han(), key, rejectId))));
		assertThat(rejected.get("status").asString()).isEqualTo("retired");
		assertStatus(team.kim(), key, detail(team.kim(), key, rejectId), rejectId, "retired");
		assertThat(listedStatus(team.kim(), key, "retired", rejectId)).isEqualTo("retired");

		JsonNode retired = ok(team.han().post(retire(key, validId), at(detail(team.han(), key, validId))));
		assertThat(retired.get("status").asString()).isEqualTo("retired");
		assertStatus(team.kim(), key, detail(team.kim(), key, validId), validId, "retired");
		assertThat(listedStatus(team.kim(), key, "retired", validId)).isEqualTo("retired");
		assertThat(ids(ok(team.kim().get(items(key) + "?status=valid")))).containsExactly(reviewId);
		assertThat(ids(ok(team.kim().get(items(key) + "?status=review")))).isEmpty();
	}

	@Test
	void 팀원이_적은_용어는_바로_유효가_되어_brief에_나오고_폐기하면_빠진다() throws Exception {
		TestTeam team = team("hitems1");
		JsonNode added = ok(team.kim().post(items("hitems1"),
				item("term", "  주문 번호는 서버가\u200b 만든다  ", "화면은 번호를 만들지 않는다.", List.of("frontend"))));
		long id = added.get("id").asLong();
		assertThat(added.get("status").asString()).isEqualTo("valid");
		assertThat(this.jdbc.queryForMap("SELECT title, author, via, updated_via FROM items WHERE id = ?", id))
			.containsEntry("title", "주문 번호는 서버가 만든다")
			.containsEntry("author", "kim")
			.containsEntry("via", "human")
			.containsEntry("updated_via", "human");
		assertThat(titles(this.briefs.reference("hitems1", "frontend", 20))).contains("주문 번호는 서버가 만든다");

		JsonNode detail = detail(team.kim(), "hitems1", id);
		assertThat(error(team.kim().post(retire("hitems1", id), at(detail)), 403)).isEqualTo("approver_only");

		ok(team.han().post(retire("hitems1", id), at(detail)));
		assertThat(this.jdbc.queryForObject("SELECT status FROM items WHERE id = ?", String.class, id)).isEqualTo("retired");
		assertThat(titles(this.briefs.reference("hitems1", "frontend", 20))).doesNotContain("주문 번호는 서버가 만든다");
		assertThat(this.jdbc.queryForList("SELECT `change` FROM item_history WHERE item_id = ? ORDER BY id", String.class, id))
			.containsExactly("create", "retire");
		assertThat(error(team.han().post(retire("hitems1", id), at(detail)), 409)).isEqualTo("retired_already");
	}

	@Test
	void 사람이_적은_결정도_검토_필요로_들어가고_승인자가_승인해야_따른다() throws Exception {
		TestTeam team = team("hitems2");
		Map<String, Object> decision = item("decision", "목록은 20건씩 준다", "한 쪽에 20건.", List.of("common"));
		assertThat(error(team.boss().post(items("hitems2"), decision), 400)).isEqualTo("invalid");
		decision.put("reason", "화면 한 쪽에 맞는 수다.");

		JsonNode added = ok(team.boss().post(items("hitems2"), decision));
		long id = added.get("id").asLong();
		assertThat(added.get("status").asString()).isEqualTo("review");
		assertThat(titles(this.briefs.binding("hitems2", "frontend"))).doesNotContain("목록은 20건씩 준다");
		assertThat(titles(this.briefs.pending("hitems2", "frontend", 20))).contains("목록은 20건씩 준다");

		JsonNode detail = detail(team.kim(), "hitems2", id);
		assertThat(error(team.kim().post(items("hitems2") + "/" + id + "/approve", at(detail)), 403))
			.isEqualTo("approver_only");
		ok(team.han().post(items("hitems2") + "/" + id + "/approve", at(detail)));
		assertThat(titles(this.briefs.binding("hitems2", "frontend"))).contains("목록은 20건씩 준다");
		assertThat(this.jdbc.queryForObject("SELECT approved_by FROM items WHERE id = ?", String.class, id)).isEqualTo("han");
	}

	@Test
	void 지키는_수단은_승인자가_따르는_중인_지켜야_할_것에만_정하고_이력에_남는다() throws Exception {
		TestTeam team = team("hguard");
		String key = "hguard";
		long id = ok(team.kim().post(items(key), item("rule", "새 마이그레이션은 해시 목록에 넣는다", "agent-rules 시험이 본다.",
				List.of("common")))).get("id").asLong();
		Map<String, Object> guard = new HashMap<>();
		guard.put("kind", "test");
		guard.put("check", ".claude/hooks/agent-rules.test.mjs");

		guard.put("updatedAt", detail(team.han(), key, id).get("updatedAt").asLong());
		assertThat(error(team.han().post(items(key) + "/" + id + "/guard", guard), 409)).isEqualTo("not_binding");
		ok(team.han().post(items(key) + "/" + id + "/approve", at(detail(team.han(), key, id))));

		guard.put("updatedAt", detail(team.kim(), key, id).get("updatedAt").asLong());
		assertThat(error(team.kim().post(items(key) + "/" + id + "/guard", guard), 403)).isEqualTo("approver_only");
		Map<String, Object> wrong = new HashMap<>(guard);
		wrong.put("kind", "review");
		assertThat(error(team.han().post(items(key) + "/" + id + "/guard", wrong), 400)).isEqualTo("invalid");
		Map<String, Object> noCheck = new HashMap<>(guard);
		noCheck.put("check", " ");
		assertThat(error(team.han().post(items(key) + "/" + id + "/guard", noCheck), 400)).isEqualTo("invalid");

		JsonNode changed = ok(team.han().post(items(key) + "/" + id + "/guard", guard));
		assertThat(changed.get("guard").get("kind").asString()).isEqualTo("test");
		assertThat(changed.get("guard").get("check").asString()).isEqualTo(".claude/hooks/agent-rules.test.mjs");
		assertThat(changed.get("history").valueStream().map(h -> h.get("change").asString()).toList()).endsWith("guard");
		assertThat(this.jdbc.queryForObject(
				"SELECT JSON_UNQUOTE(JSON_EXTRACT(snapshot, '$.guard_kind')) FROM item_history WHERE item_id = ? ORDER BY id DESC LIMIT 1",
				String.class, id)).isEqualTo("test");
		assertThat(titles(this.briefs.binding(key, "frontend"))).contains("새 마이그레이션은 해시 목록에 넣는다");
		assertThat(this.briefs.bindingGuards(key, "frontend")).hasSize(1);
		JsonNode row = ok(team.kim().get(items(key) + "?status=valid")).get("items").get(0);
		assertThat(row.get("guard").get("kind").asString()).isEqualTo("test");

		assertThat(error(team.han().post(items(key) + "/" + id + "/guard", guard), 409)).isEqualTo("changed");

		long now = System.currentTimeMillis();
		for (long at : List.of(now - 40L * 86_400_000, now - 3_600_000, now - 60_000)) {
			this.jdbc.update("INSERT INTO work_logs(project,author,agent_role,summary,changed,created_at) "
					+ "VALUES (?,'kim','frontend','지적받음','고쳤다.',?)", key, at);
			long log = this.jdbc.queryForObject("SELECT max(id) FROM work_logs WHERE project = ?", Long.class, key);
			this.jdbc.update("INSERT INTO work_log_items(log_id,item_id,project,slip) VALUES (?,?,?,1)", log, id, key);
		}
		JsonNode slipped = ok(team.lee().get(items(key) + "/slipped"));
		assertThat(slipped.size()).isEqualTo(1);
		assertThat(slipped.get(0).get("id").asLong()).isEqualTo(id);
		assertThat(slipped.get(0).get("slips").asInt()).isEqualTo(2);
		assertThat(slipped.get(0).get("guard").get("kind").asString()).isEqualTo("test");
		Map<String, Object> clear = new HashMap<>();
		clear.put("updatedAt", changed.get("updatedAt").asLong());
		assertThat(ok(team.han().post(items(key) + "/" + id + "/guard", clear)).get("guard").isNull()).isTrue();
		assertThat(this.briefs.bindingGuards(key, "frontend")).isEmpty();
	}

	@Test
	void 오래_지적도_인용도_없는_글_규칙만_지울지_묻는다() throws Exception {
		String key = "hunused";
		TestTeam team = team(key);
		long old = approvedRule(team, key, "오래된 글 규칙");
		long cited = approvedRule(team, key, "최근에 인용된 글 규칙");
		long guarded = approvedRule(team, key, "검사가 지키는 규칙");
		long fresh = approvedRule(team, key, "새로 승인된 글 규칙");
		long now = System.currentTimeMillis();
		long longAgo = now - 90L * 86_400_000;
		for (long id : List.of(old, cited, guarded)) {
			this.jdbc.update("UPDATE items SET created_at = ?, approved_at = ?, updated_at = ? WHERE id = ?", longAgo, longAgo, longAgo, id);
		}
		this.jdbc.update("UPDATE items SET guard_kind = 'lint', guard_check = 'web/.oxlintrc.json' WHERE id = ?", guarded);
		logCiting(key, old, now - 70L * 86_400_000);
		logCiting(key, cited, now - 86_400_000);

		JsonNode unused = ok(team.lee().get(items(key) + "/unused"));
		assertThat(unused.size()).isEqualTo(1);
		assertThat(unused.get(0).get("id").asLong()).isEqualTo(old);
		assertThat(unused.get(0).get("approvedAt").asLong()).isEqualTo(longAgo);
		assertThat(unused.get(0).get("lastUsedAt").asLong()).isEqualTo(now - 70L * 86_400_000);
		assertThat(unused.valueStream().map(n -> n.get("id").asLong()).toList()).doesNotContain(cited, guarded, fresh);
	}

	private long approvedRule(TestTeam team, String key, String title) throws Exception {
		long id = ok(team.kim().post(items(key), item("rule", title, "요약", List.of("common")))).get("id").asLong();
		ok(team.han().post(items(key) + "/" + id + "/approve", at(detail(team.han(), key, id))));
		return id;
	}

	private void logCiting(String key, long itemId, long at) {
		this.jdbc.update("INSERT INTO work_logs(project,author,agent_role,summary,changed,created_at) "
				+ "VALUES (?,'kim','frontend','근거로 씀','고쳤다.',?)", key, at);
		long log = this.jdbc.queryForObject("SELECT max(id) FROM work_logs WHERE project = ?", Long.class, key);
		this.jdbc.update("INSERT INTO work_log_items(log_id,item_id,project,slip) VALUES (?,?,?,0)", log, itemId, key);
	}

	@Test
	void 승인_전_항목은_적은_사람과_승인자가_거두고_남은_거두지_못한다() throws Exception {
		TestTeam team = team("hitems3");
		JsonNode mine = ok(team.kim().post(items("hitems3"), item("rule", "PR은 둘이 본다", "리뷰어 둘.", List.of("common"))));
		long id = mine.get("id").asLong();
		assertThat(mine.get("status").asString()).isEqualTo("review");
		JsonNode detail = detail(team.kim(), "hitems3", id);

		assertThat(error(team.lee().post(retire("hitems3", id), at(detail)), 403)).isEqualTo("not_yours");
		ok(team.kim().post(retire("hitems3", id), at(detail)));
		assertThat(this.jdbc.queryForObject("SELECT status FROM items WHERE id = ?", String.class, id)).isEqualTo("retired");
		assertThat(titles(this.briefs.pending("hitems3", "frontend", 20))).doesNotContain("PR은 둘이 본다");

		JsonNode other = ok(team.lee().post(items("hitems3"), item("contract", "주소는 /api로 시작한다", "약속.", List.of("common"))));
		JsonNode otherDetail = detail(team.lee(), "hitems3", other.get("id").asLong());
		ok(team.han().post(retire("hitems3", other.get("id").asLong()), at(otherDetail)));
	}

	@Test
	void 틀린_입력과_비밀_값과_겹친_제목과_다른_프로젝트는_받지_않는다() throws Exception {
		TestTeam team = team("hitems4");
		String path = items("hitems4");
		assertThat(error(team.kim().post(path, item("term", " ", "요약", List.of("common"))), 400)).isEqualTo("invalid");
		assertThat(error(team.kim().post(path, item("term", "가".repeat(121), "요약", List.of("common"))), 400)).isEqualTo("invalid");
		assertThat(error(team.kim().post(path, item("term", "제목", "", List.of("common"))), 400)).isEqualTo("invalid");
		assertThat(error(team.kim().post(path, item("term", "제목", "가".repeat(301), List.of("common"))), 400)).isEqualTo("invalid");
		assertThat(error(team.kim().post(path, item("bug", "제목", "요약", List.of("common"))), 400)).isEqualTo("invalid");
		assertThat(error(team.kim().post(path, item("term", "제목", "요약", List.of())), 400)).isEqualTo("invalid");
		assertThat(error(team.kim().post(path, item("term", "제목", "요약", List.of("lead"))), 400)).isEqualTo("invalid");
		Map<String, Object> secret = item("term", "배포 토큰", "요약", List.of("common"));
		secret.put("body", "garlic_m_abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG");
		assertThat(error(team.kim().post(path, secret), 400)).isEqualTo("secret");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM items WHERE project = 'hitems4'", Integer.class)).isZero();

		ok(team.kim().post(path, item("term", "같은 제목", "요약", List.of("common"))));
		assertThat(error(team.lee().post(path, item("term", "같은 제목", "다른 요약", List.of("common"))), 409))
			.isEqualTo("title_taken");
		ok(team.lee().post(path, item("rule", "같은 제목", "규칙 요약", List.of("common"))));

		JsonNode review = ok(team.kim().post(path, item("rule", "읽은 뒤 바뀜", "요약", List.of("common"))));
		long id = review.get("id").asLong();
		JsonNode detail = detail(team.kim(), "hitems4", id);
		Map<String, Object> stale = new HashMap<>(at(detail));
		stale.put("updatedAt", detail.get("updatedAt").asLong() - 1);
		assertThat(error(team.kim().post(retire("hitems4", id), stale), 409)).isEqualTo("changed");
		assertThat(error(team.kim().post(retire("hitems4", id), Map.of()), 400)).isEqualTo("invalid");
		assertThat(error(team.kim().post(retire("hitems4", 999_999), at(detail)), 404)).isEqualTo("not_found");

		TestTeam other = team("hitems5");
		Browser stranger = TestTeam.join(this.port, other.boss(), "hitems5", "park@garlic.test", "approver");
		assertThat(error(stranger.post(path, item("term", "남의 프로젝트", "요약", List.of("common"))), 404))
			.isEqualTo("not_found");
		assertThat(error(stranger.post(retire("hitems4", id), at(detail)), 404)).isEqualTo("not_found");
		assertThat(error(stranger.post(retire("hitems5", id), at(detail)), 404)).isEqualTo("not_found");
		assertThat(team.kim().postWith(path, item("term", "x", "y", List.of("common")), team.kim().origin(), null)
			.statusCode()).isEqualTo(403);
	}

	@Test
	void 팀원도_항목_목록을_거르고_나눠_읽으며_답은_승인자와_같다() throws Exception {
		TestTeam team = team("hitems6");
		String word = "목록거름";
		long contract = ok(team.kim().post(items("hitems6"),
				item("contract", word + " 약속", "요약", List.of("backend", "frontend")))).get("id").asLong();
		long rule = ok(team.kim().post(items("hitems6"), item("rule", word + " 규칙", "요약", List.of("backend"))))
			.get("id").asLong();
		Map<String, Object> withBody = item("term", word + " 용어", "요약", List.of("qa"));
		withBody.put("body", "본문에만 있는 낱말 " + word + "본문");
		long term = ok(team.lee().post(items("hitems6"), withBody)).get("id").asLong();
		ok(team.han().post(items("hitems6") + "/" + contract + "/approve", at(detail(team.han(), "hitems6", contract))));

		JsonNode all = ok(team.kim().get(items("hitems6") + "?q=" + word));
		assertThat(all.get("total").asInt()).isEqualTo(3);
		assertThat(ids(all)).containsExactly(contract, term, rule);
		assertThat(all.get("items").get(0).get("approvedBy").asString()).isEqualTo("han");
		assertThat(all.get("items").get(0).has("body")).isFalse();
		assertThat(ids(ok(team.kim().get(items("hitems6") + "?status=review")))).containsExactly(rule);
		assertThat(ids(ok(team.kim().get(items("hitems6") + "?kind=term")))).containsExactly(term);
		assertThat(ids(ok(team.kim().get(items("hitems6") + "?role=frontend")))).containsExactly(contract);
		assertThat(ids(ok(team.kim().get(items("hitems6") + "?q=" + word + "본문")))).containsExactly(term);
		assertThat(ids(ok(team.kim().get(items("hitems6") + "?q=" + word + "본문%20용어%20" + word)))).containsExactly(term);
		assertThat(ok(team.kim().get(items("hitems6") + "?q=" + word + "%20없는낱말")).get("total").asInt()).isZero();
		assertThat(ids(ok(team.kim().get(items("hitems6") + "?q=용어%C2%A0" + word + "%E3%80%80용어")))).containsExactly(term);
		assertThat(ids(ok(team.kim().get(items("hitems6") + "?q=" + word + "%20용%20어%20본%20문%20에%20만%20요약%20버림")))).containsExactly(term);
		JsonNode page = ok(team.kim().get(items("hitems6") + "?limit=2&offset=1"));
		assertThat(page.get("limit").asInt()).isEqualTo(2);
		assertThat(page.get("offset").asInt()).isEqualTo(1);
		assertThat(ids(page)).containsExactly(term, rule);
		assertThat(ok(team.kim().get(items("hitems6") + "?limit=1000&offset=-5")).get("limit").asInt()).isEqualTo(100);

		for (String query : List.of("", "?q=" + word, "?status=review", "?kind=term", "?role=frontend", "?limit=1&offset=1")) {
			assertThat(ok(team.kim().get(items("hitems6") + query))).isEqualTo(ok(team.han().get(items("hitems6") + query)));
		}

		assertThat(error(team.kim().get(items("hitems6") + "?status=done"), 400)).isEqualTo("invalid");
		assertThat(error(team.kim().get(items("hitems6") + "?kind=memo"), 400)).isEqualTo("invalid");
		assertThat(error(team.kim().get(items("hitems6") + "?role=devops"), 400)).isEqualTo("invalid");
		assertThat(error(team.kim().get(items("hitems6") + "?offset=abc"), 400)).isEqualTo("invalid");
	}

	@Test
	void 팀원도_항목_하나를_바뀐_기록까지_읽고_답은_승인자와_같다() throws Exception {
		TestTeam team = team("hitems7");
		Map<String, Object> rule = item("rule", "배포는 금요일에 하지 않는다", "주말 장애를 피한다.", List.of("backend"));
		rule.put("body", "금요일 오후에는 머지만 한다.");
		long id = ok(team.kim().post(items("hitems7"), rule)).get("id").asLong();
		ok(team.han().post(items("hitems7") + "/" + id + "/approve", at(detail(team.han(), "hitems7", id))));

		JsonNode mine = detail(team.kim(), "hitems7", id);
		assertThat(mine.get("status").asString()).isEqualTo("valid");
		assertThat(mine.get("body").asString()).isEqualTo("금요일 오후에는 머지만 한다.");
		assertThat(mine.get("approvedBy").asString()).isEqualTo("han");
		assertThat(mine.get("replaces").isNull()).isTrue();
		assertThat(mine.get("history").valueStream().map(node -> node.get("change").asString()).toList())
			.containsExactly("create", "approve");
		assertThat(mine).isEqualTo(detail(team.han(), "hitems7", id));

		assertThat(error(team.kim().get(items("hitems7") + "/999999"), 404)).isEqualTo("not_found");
		assertThat(error(team.kim().get(items("hitems7") + "/abc"), 400)).isEqualTo("invalid");
		TestTeam other = team("hitems8");
		Browser stranger = TestTeam.join(this.port, other.boss(), "hitems8", "park@garlic.test", "approver");
		assertThat(error(stranger.get(items("hitems7") + "/" + id), 404)).isEqualTo("not_found");
		assertThat(error(stranger.get(items("hitems7")), 404)).isEqualTo("not_found");
		assertThat(error(stranger.get(items("hitems8") + "/" + id), 404)).isEqualTo("not_found");
	}

	@Test
	void 대체_제안은_옛_항목과_잇고_승인하면_옛_항목에서_새_항목을_가리킨다() throws Exception {
		TestTeam team = team("hitems9");
		long old = ok(team.han().post(items("hitems9"), item("term", "목록 API는 한 번에 20건씩 준다", "요약", List.of("common"))))
			.get("id")
			.asLong();
		long now = System.currentTimeMillis();
		this.jdbc.update("INSERT INTO items(project,title,kind,status,summary,body,reason,author,via,created_at,"
				+ "updated_at,updated_by,updated_via,replaces) VALUES ('hitems9','목록 API는 한 번에 30건씩 준다','contract',"
				+ "'review','요약','쪽 번호는 1부터 센다.','이유','kim','agent',?,?,'kim','agent',?)", now, now, old);
		long proposal = this.jdbc.queryForObject("SELECT id FROM items WHERE project = 'hitems9' AND replaces = ?",
				Long.class, old);
		this.jdbc.update(ItemRepository.HISTORY, "create", proposal);
		this.jdbc.update("INSERT INTO item_roles(item_id, project, role) VALUES (?,'hitems9','backend')", proposal);

		JsonNode before = detail(team.kim(), "hitems9", proposal);
		assertThat(before.get("status").asString()).isEqualTo("review");
		assertThat(before.get("body").asString()).isEqualTo("쪽 번호는 1부터 센다.");
		assertThat(before.get("reason").asString()).isEqualTo("이유");
		assertThat(before.get("roles").valueStream().map(JsonNode::asString).toList()).containsExactly("backend");
		assertThat(before.get("replaces").get("id").asLong()).isEqualTo(old);
		assertThat(before.get("replaces").get("status").asString()).isEqualTo("valid");
		assertThat(before.get("replacedBy").isNull()).isTrue();
		assertThat(before.get("history")).hasSize(1);

		ok(team.han().post(items("hitems9") + "/" + proposal + "/approve", at(before)));

		JsonNode after = detail(team.kim(), "hitems9", proposal);
		assertThat(after.get("approvedBy").asString()).isEqualTo("han");
		assertThat(after.get("history").get(1).get("changedBy").asString()).isEqualTo("han");
		assertThat(after.get("history").get(1).get("via").asString()).isEqualTo("human");
		JsonNode retired = detail(team.kim(), "hitems9", old);
		assertThat(retired.get("status").asString()).isEqualTo("retired");
		assertThat(retired.get("replacedBy").get("id").asLong()).isEqualTo(proposal);
		assertThat(retired.get("replacedBy").get("title").asString()).isEqualTo("목록 API는 한 번에 30건씩 준다");
	}

	@Test
	void 승인한_항목은_분류의_사람_승인을_꺼도_지켜야_할_것에_남는다() throws Exception {
		TestTeam team = team("hitems10");
		Map<String, Object> rule = item("rule", "배포는 화요일에 한다", "주 한 번.", List.of("common"));
		long id = ok(team.kim().post(items("hitems10"), rule)).get("id").asLong();
		ok(team.han().post(items("hitems10") + "/" + id + "/approve", at(detail(team.han(), "hitems10", id))));

		this.jdbc.update("UPDATE kinds SET needs_approval = 0 WHERE project = 'hitems10' AND `key` = 'rule'");
		assertThat(titles(this.briefs.binding("hitems10", "frontend"))).contains("배포는 화요일에 한다");
		assertThat(titles(this.briefs.reference("hitems10", "frontend", 20))).doesNotContain("배포는 화요일에 한다");

		long later = ok(team.kim().post(items("hitems10"), item("rule", "배포 전에 알린다", "채널에 적는다.", List.of("common"))))
			.get("id")
			.asLong();
		assertThat(this.jdbc.queryForObject("SELECT status FROM items WHERE id = ?", String.class, later)).isEqualTo("valid");
		assertThat(titles(this.briefs.binding("hitems10", "frontend"))).doesNotContain("배포 전에 알린다");
		assertThat(titles(this.briefs.reference("hitems10", "frontend", 20))).contains("배포 전에 알린다");
	}

	@Test
	void 본문은_20000자_이유는_2000자까지_받는다() throws Exception {
		TestTeam team = team("hitems11");
		String path = items("hitems11");
		Map<String, Object> longBody = item("term", "본문 길이 시험", "요약", List.of("common"));
		longBody.put("body", "가".repeat(20_001));
		HttpResponse<String> refused = team.kim().post(path, longBody);
		assertThat(error(refused, 400)).isEqualTo("invalid");
		assertThat(refused.body()).contains("본문은 20000자까지예요(지금 20001자)").contains("본문에는 그 경로를 적어 주세요");
		Map<String, Object> longReason = item("term", "이유 길이 시험", "요약", List.of("common"));
		longReason.put("reason", "가".repeat(2_001));
		HttpResponse<String> reasonRefused = team.kim().post(path, longReason);
		assertThat(error(reasonRefused, 400)).isEqualTo("invalid");
		assertThat(reasonRefused.body()).contains("이유는 2000자까지예요(지금 2001자)").contains("버린 대안만 줄여 적어 주세요");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM items WHERE project = 'hitems11'", Integer.class)).isZero();

		longBody.put("body", "가".repeat(20_000));
		ok(team.kim().post(path, longBody));
		longReason.put("reason", "가".repeat(2_000));
		ok(team.kim().post(path, longReason));
	}

	@Test
	void 웹의_입력_거절은_화면의_칸_이름으로_고칠_방법을_알린다() throws Exception {
		TestTeam team = team("hitems13");
		String path = items("hitems13");

		HttpResponse<String> noRoles = team.kim().post(path, item("term", "역할 없음", "요약", List.of()));
		assertThat(error(noRoles, 400)).isEqualTo("invalid");
		assertThat(noRoles.body()).contains("받는 파트를 하나 이상 골라 주세요.");

		HttpResponse<String> unknownRole = team.kim().post(path, item("term", "없는 역할", "요약", List.of("nobody")));
		assertThat(error(unknownRole, 400)).isEqualTo("invalid");
		assertThat(unknownRole.body()).contains("이 프로젝트에 없거나 꺼 둔 파트예요(nobody). 파트를 다시 골라 주세요.");

		HttpResponse<String> longTitle = team.kim().post(path, item("term", "가".repeat(121), "요약", List.of("common")));
		assertThat(error(longTitle, 400)).isEqualTo("invalid");
		assertThat(longTitle.body()).contains("제목은 1~120자예요(지금 121자). 한 문장으로 된 사실로 줄여 주세요.");

		HttpResponse<String> longSummary = team.kim().post(path, item("term", "긴 요약", "가".repeat(301), List.of("common")));
		assertThat(error(longSummary, 400)).isEqualTo("invalid");
		assertThat(longSummary.body()).contains("요약은 1~300자예요(지금 301자). 두 문장 이내로 줄이고 나머지는 본문에 적어 주세요.");

		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM items WHERE project = 'hitems13'", Integer.class)).isZero();
	}

	@Test
	void 첫_화면은_승인_대기_수와_오래된_다섯_건을_보여_준다() throws Exception {
		TestTeam team = team("hitems12");
		List<Long> ids = new ArrayList<>();
		for (int i = 1; i <= 7; i++) {
			ids.add(ok(team.kim().post(items("hitems12"), item("rule", "대기 규칙 " + i, "요약", List.of("common"))))
				.get("id")
				.asLong());
		}
		ok(team.kim().post(items("hitems12"), item("term", "대기 아닌 용어", "요약", List.of("common"))));

		JsonNode waiting = ok(team.kim().get("/api/projects/hitems12/overview")).get("waiting");
		assertThat(waiting.get("count").asInt()).isEqualTo(7);
		assertThat(waiting.get("items").valueStream().map(node -> node.get("id").asLong()).toList())
			.containsExactlyElementsOf(ids.subList(0, 5));
		assertThat(waiting.get("items").get(0).get("title").asString()).isEqualTo("대기 규칙 1");
		assertThat(waiting.get("oldestCreatedAt").asLong()).isEqualTo(waiting.get("items").get(0).get("createdAt").asLong());
	}

	private TestTeam team(String key) throws Exception {
		return TestTeam.make(this.port, key);
	}

	private JsonNode detail(Browser reader, String key, long id) throws Exception {
		return ok(reader.get(items(key) + "/" + id));
	}

	private static String items(String key) {
		return "/api/projects/" + key + "/items";
	}

	private static String retire(String key, long id) {
		return items(key) + "/" + id + "/retire";
	}

	private static Map<String, Object> item(String kind, String title, String summary, List<String> roles) {
		Map<String, Object> body = new HashMap<>();
		body.put("kind", kind);
		body.put("title", title);
		body.put("summary", summary);
		body.put("body", "");
		body.put("reason", "");
		body.put("roles", roles);
		return body;
	}

	private static Map<String, Object> at(JsonNode item) {
		Map<String, Object> body = new HashMap<>();
		body.put("updatedAt", item.get("updatedAt").asLong());
		return body;
	}

	private void assertStatus(Browser reader, String key, JsonNode json, long id, String status) throws Exception {
		assertThat(json.get("status").asString()).isEqualTo(status);
		assertThat(detail(reader, key, id).get("status").asString()).isEqualTo(status);
		assertThat(this.jdbc.queryForObject("SELECT status FROM items WHERE id = ?", String.class, id)).isEqualTo(status);
		assertThat(this.jdbc.queryForObject(
				"SELECT JSON_UNQUOTE(JSON_EXTRACT(snapshot, '$.status')) FROM item_history WHERE item_id = ? ORDER BY id DESC LIMIT 1",
				String.class, id)).isEqualTo(status);
	}

	private String listedStatus(Browser reader, String key, String status, long id) throws Exception {
		JsonNode list = ok(reader.get(items(key) + "?status=" + status));
		JsonNode row = list.get("items").valueStream().filter(node -> node.get("id").asLong() == id).findFirst().orElseThrow();
		return row.get("status").asString();
	}

	private static List<String> titles(List<ItemLineDto> lines) {
		return lines.stream().map(ItemLineDto::title).toList();
	}

	private static List<Long> ids(JsonNode list) {
		return list.get("items").valueStream().map(node -> node.get("id").asLong()).toList();
	}

	private JsonNode ok(HttpResponse<String> response) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return new Browser(this.port).json(response);
	}

	private String error(HttpResponse<String> response, int status) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		JsonNode body = new Browser(this.port).json(response);
		assertThat(body.get("message").asString()).isNotBlank();
		return body.get("error").asString();
	}

}
