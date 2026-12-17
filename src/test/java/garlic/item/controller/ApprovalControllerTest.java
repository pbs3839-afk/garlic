package garlic.item.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import garlic.TestDb;
import garlic.TestTeam;
import garlic.common.ApiError;
import garlic.item.repository.ItemRepository;
import garlic.item.service.ApprovalService;
import garlic.login.controller.Browser;
import garlic.member.repository.SeatRepository;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.NullNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = { "garlic.login.fake=true", "garlic.auth.limit.max-failures=0" })
class ApprovalControllerTest {

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private SeatRepository people;

	@Autowired
	private ApprovalService approvals;

	@Autowired
	private TransactionTemplate transaction;

	@Test
	void 팀원도_검토_대기를_읽고_대체_제안은_옛_항목을_같이_받으며_답은_승인자와_같다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "review1");
		long old = add(team.han(), "review1", "term", "목록은 20건씩 준다");
		long proposal = proposal("review1", "목록은 50건씩 준다", old);
		long rule = add(team.kim(), "review1", "rule", "PR은 둘이 본다");

		JsonNode mine = ok(team.kim().get(reviews("review1")));
		assertThat(mine.get("waiting").get("count").asInt()).isEqualTo(2);
		assertThat(mine.get("waiting").get("oldestCreatedAt").asLong())
			.isEqualTo(mine.get("items").get(0).get("createdAt").asLong());
		assertThat(ids(mine)).containsExactly(proposal, rule);
		assertThat(mine.get("items").get(0).get("replaces").get("id").asLong()).isEqualTo(old);
		assertThat(mine.get("items").get(0).get("replaces").get("status").asString()).isEqualTo("valid");
		assertThat(mine.get("items").get(1).get("replaces").isNull()).isTrue();
		assertThat(mine.get("items").get(1).get("author").asString()).isEqualTo("kim");

		assertThat(ok(team.han().get(reviews("review1")))).isEqualTo(mine);
	}

	@Test
	void 승인자와_주인은_승인하고_반려하고_고치며_이력에_그_자리의_이름이_남는다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "review2");
		long old = add(team.han(), "review2", "term", "쿠폰은 주문당 한 장");
		long proposal = proposal("review2", "쿠폰은 주문당 두 장까지", old);
		long rejected = add(team.kim(), "review2", "rule", "배포는 금요일에 한다");
		long edited = add(team.kim(), "review2", "rule", "주문 상태는 소문자로 적는다");

		JsonNode approved = ok(team.han().post(item("review2", proposal) + "/approve", at(read(team.han(), "review2", proposal))));
		assertThat(approved.propertyNames()).containsExactly("id", "status", "retired");
		assertThat(approved.get("status").asString()).isEqualTo("valid");
		assertThat(approved.get("retired").asLong()).isEqualTo(old);
		assertThat(this.jdbc.queryForMap("SELECT status, approved_by, updated_by, updated_via FROM items WHERE id = ?",
				proposal))
			.containsEntry("status", "valid")
			.containsEntry("approved_by", "han")
			.containsEntry("updated_by", "han")
			.containsEntry("updated_via", "human");
		assertThat(this.jdbc.queryForObject("SELECT replaced_by FROM items WHERE id = ?", Long.class, old))
			.isEqualTo(proposal);
		assertThat(history(proposal)).containsExactly("create", "approve");

		JsonNode retired = ok(team.boss().post(item("review2", rejected) + "/reject", at(read(team.boss(), "review2", rejected))));
		assertThat(retired.propertyNames()).containsExactly("id", "status");
		assertThat(retired.get("status").asString()).isEqualTo("retired");
		assertThat(this.jdbc.queryForObject("SELECT updated_by FROM items WHERE id = ?", String.class, rejected))
			.isEqualTo("boss");
		assertThat(history(rejected)).containsExactly("create", "reject");

		long readAt = read(team.han(), "review2", edited).get("updatedAt").asLong();
		JsonNode changed = ok(team.han().patch(item("review2", edited), edit("주문 상태 값은 영어 소문자로 적는다",
				"API 응답과 저장 값 모두.", List.of("frontend", "qa", "frontend"), readAt)));
		assertThat(changed.get("title").asString()).isEqualTo("주문 상태 값은 영어 소문자로 적는다");
		assertThat(changed.get("roles").valueStream().map(JsonNode::asString).toList()).containsExactly("frontend", "qa");
		assertThat(changed.get("updatedAt").asLong()).isGreaterThan(readAt);
		assertThat(changed).isEqualTo(ok(team.han().get(reviews("review2"))).get("items").get(0));
		assertThat(this.jdbc.queryForMap("SELECT updated_by, author, status FROM items WHERE id = ?", edited))
			.containsEntry("updated_by", "han")
			.containsEntry("author", "kim")
			.containsEntry("status", "review");
		assertThat(history(edited)).containsExactly("create", "edit");
	}

	@Test
	void 본문이_null이면_승인도_반려도_고치기도_400이다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "review3");
		long id = add(team.kim(), "review3", "rule", "본문 없이 보낸 요청");

		assertThat(error(team.han().post(item("review3", id) + "/approve", NullNode.getInstance()), 400))
			.isEqualTo("invalid");
		assertThat(error(team.han().post(item("review3", id) + "/reject", NullNode.getInstance()), 400))
			.isEqualTo("invalid");
		assertThat(error(team.han().patch(item("review3", id), NullNode.getInstance()), 400)).isEqualTo("invalid");
		for (ThrowingCallable call : List.<ThrowingCallable>of(() -> this.approvals.approve("review3", id, null, "han"),
				() -> this.approvals.reject("review3", id, null, "han"), () -> this.approvals.edit("review3", id, null, "han"))) {
			assertThatThrownBy(call).isInstanceOfSatisfying(ApiError.class,
					e -> assertThat(e.code()).isEqualTo("invalid"));
		}
		assertThat(this.jdbc.queryForObject("SELECT status FROM items WHERE id = ?", String.class, id)).isEqualTo("review");
		assertThat(history(id)).containsExactly("create");
	}

	@Test
	void 대체_제안을_승인하면_같은_항목을_바꾸자는_다른_제안은_승인되지_않는다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "review8");
		long old = add(team.han(), "review8", "term", "쿠폰은 주문당 한 장");
		long first = proposal("review8", "쿠폰은 주문당 두 장까지", old);
		long second = proposal("review8", "쿠폰은 금액 제한만 둔다", old);

		ok(team.han().post(item("review8", first) + "/approve", at(read(team.han(), "review8", first))));

		assertThat(history(old)).containsExactly("create", "retire");
		JsonNode waiting = ok(team.kim().get(reviews("review8")));
		assertThat(ids(waiting)).containsExactly(second);
		assertThat(waiting.get("items").get(0).get("replaces").get("status").asString()).isEqualTo("retired");
		assertThat(error(team.han().post(item("review8", second) + "/approve", at(read(team.han(), "review8", second))), 409))
			.isEqualTo("replaced_already");
		assertThat(this.jdbc.queryForObject("SELECT status FROM items WHERE id = ?", String.class, second))
			.isEqualTo("review");
	}

	@Test
	void 프로젝트_잠금을_기다리는_동안_승인자에서_빠지면_승인도_반려도_고치기도_못_한다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "review11");
		long id = add(team.kim(), "review11", "rule", "배포는 화요일에 한다");
		Map<String, Object> stamp = at(read(team.han(), "review11", id));
		for (String action : List.of("approve", "reject", "edit")) {
			this.jdbc.update("UPDATE project_people SET role = 'approver' WHERE project = 'review11' AND name = 'han'");
			CountDownLatch locked = new CountDownLatch(1);
			CountDownLatch go = new CountDownLatch(1);
			ExecutorService pool = Executors.newFixedThreadPool(2);
			try {
				// 주인이 역할을 바꿀 때처럼 프로젝트 줄을 잡고, 한이 요청을 보낸 뒤에 한을 팀원으로 바꾼다.
				Future<?> demoting = pool.submit(() -> this.transaction.executeWithoutResult(tx -> {
					this.people.lockProject("review11");
					locked.countDown();
					await(go);
					this.jdbc.update("UPDATE project_people SET role = 'member' WHERE project = 'review11' AND name = 'han'");
				}));
				assertThat(locked.await(30, TimeUnit.SECONDS)).isTrue();
				Future<HttpResponse<String>> acting = pool.submit(() -> switch (action) {
					case "approve" -> team.han().post(item("review11", id) + "/approve", stamp);
					case "reject" -> team.han().post(item("review11", id) + "/reject", stamp);
					default -> team.han().patch(item("review11", id),
							edit("배포는 수요일에 한다", "s", List.of("common"), (long) stamp.get("updatedAt")));
				});

				Thread.sleep(500);
				assertThat(acting.isDone()).as(action + "은 잠금을 기다린다").isFalse();
				go.countDown();
				demoting.get(30, TimeUnit.SECONDS);
				assertThat(error(acting.get(30, TimeUnit.SECONDS), 403)).as(action).isEqualTo("approver_only");
			}
			finally {
				go.countDown();
				pool.shutdownNow();
			}
		}
		assertThat(this.jdbc.queryForObject("SELECT status FROM items WHERE id = ?", String.class, id)).isEqualTo("review");
		assertThat(history(id)).containsExactly("create");
	}

	@Test
	void 같은_항목을_이미_대신하는_유효_항목이_있으면_제목_충돌이_아니라_그_번호를_알린다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "review12");
		long old = add(team.han(), "review12", "term", "쿠폰은 주문당 한 장");
		long now = System.currentTimeMillis();
		// 승인이 필요 없는 종류로 에이전트가 바로 넣은 유효 항목이 옛 항목을 대신한다. 옛 항목은 아직 유효하다.
		this.jdbc.update("INSERT INTO items(project,title,kind,status,summary,body,reason,author,via,created_at,"
				+ "updated_at,updated_by,updated_via,replaces) VALUES ('review12','쿠폰은 주문당 세 장까지','term','valid',"
				+ "'요약','','이유','kim','agent',?,?,'kim','agent',?)", now, now, old);
		long existing = this.jdbc.queryForObject(
				"SELECT id FROM items WHERE project = 'review12' AND title = '쿠폰은 주문당 세 장까지'", Long.class);
		long proposal = proposal("review12", "쿠폰은 주문당 두 장까지", old);

		HttpResponse<String> response = team.han().post(item("review12", proposal) + "/approve",
				at(read(team.han(), "review12", proposal)));
		assertThat(error(response, 409)).isEqualTo("replaced_already");
		assertThat(new Browser(this.port).json(response).get("message").asString()).contains("#" + existing);
		assertThat(this.jdbc.queryForObject("SELECT status FROM items WHERE id = ?", String.class, proposal))
			.isEqualTo("review");
		assertThat(this.jdbc.queryForObject("SELECT status FROM items WHERE id = ?", String.class, old)).isEqualTo("valid");
	}

	@Test
	void 제목이_같은_유효_항목이_있으면_승인하지_못한다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "review9");
		long now = System.currentTimeMillis();
		this.jdbc.update("INSERT INTO items(project,title,kind,status,summary,body,reason,author,via,approved_by,"
				+ "approved_at,created_at,updated_at,updated_by,updated_via) VALUES ('review9','브랜치는 기능별로 나눈다','rule',"
				+ "'valid','요약','','이유','lee','human','boss',?,?,?,'lee','human')", now, now, now);
		long proposal = proposal("review9", "브랜치는 기능별로 나눈다", null);

		assertThat(error(team.han().post(item("review9", proposal) + "/approve", at(read(team.han(), "review9", proposal))),
				409))
			.isEqualTo("title_taken");
		assertThat(this.jdbc.queryForObject("SELECT status FROM items WHERE id = ?", String.class, proposal))
			.isEqualTo("review");
	}

	@Test
	void 고치기는_길이와_역할을_확인하고_어긋나면_아무것도_바꾸지_않는다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "review10");
		long id = add(team.kim(), "review10", "rule", "리뷰는 하루 안에 한다");
		long readAt = read(team.han(), "review10", id).get("updatedAt").asLong();

		for (Map<String, Object> wrong : List.of(edit("가".repeat(121), "s", List.of("common"), readAt),
				edit("t", "가".repeat(301), List.of("common"), readAt), edit("t", "s", List.of(), readAt))) {
			assertThat(error(team.han().patch(item("review10", id), wrong), 400)).isEqualTo("invalid");
		}
		HttpResponse<String> ghost = team.han().patch(item("review10", id), edit("t", "s", List.of("ghost"), readAt));
		assertThat(error(ghost, 400)).isEqualTo("invalid");
		assertThat(new Browser(this.port).json(ghost).get("message").asString()).contains("ghost");
		assertThat(read(team.han(), "review10", id).get("updatedAt").asLong()).isEqualTo(readAt);
		assertThat(history(id)).containsExactly("create");
	}

	@Test
	void 팀원은_승인도_반려도_고치기도_못_하고_403이다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "review4");
		long id = add(team.kim(), "review4", "rule", "리뷰는 하루 안에 한다");
		Map<String, Object> stamp = at(read(team.kim(), "review4", id));

		assertThat(error(team.kim().post(item("review4", id) + "/approve", stamp), 403)).isEqualTo("approver_only");
		assertThat(error(team.kim().post(item("review4", id) + "/reject", stamp), 403)).isEqualTo("approver_only");
		assertThat(error(team.kim().patch(item("review4", id), edit("t", "s", List.of("common"),
				(long) stamp.get("updatedAt"))), 403)).isEqualTo("approver_only");
		assertThat(error(team.kim().post(item("review4", 999_999) + "/approve", stamp), 403)).isEqualTo("approver_only");
		assertThat(this.jdbc.queryForObject("SELECT status FROM items WHERE id = ?", String.class, id)).isEqualTo("review");
		assertThat(history(id)).containsExactly("create");
	}

	@Test
	void 읽은_뒤에_바뀐_항목은_409이고_읽은_때가_없거나_없는_번호면_받지_않는다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "review5");
		long id = add(team.kim(), "review5", "rule", "PR은 한 명이 본다");
		long stale = read(team.han(), "review5", id).get("updatedAt").asLong() - 1;

		assertThat(error(team.han().post(item("review5", id) + "/approve", Map.of("updatedAt", stale)), 409))
			.isEqualTo("changed");
		assertThat(error(team.han().post(item("review5", id) + "/reject", Map.of("updatedAt", stale)), 409))
			.isEqualTo("changed");
		assertThat(error(team.han().patch(item("review5", id), edit("바꾼 제목", "s", List.of("common"), stale)), 409))
			.isEqualTo("changed");
		assertThat(error(team.han().post(item("review5", id) + "/approve", Map.of()), 400)).isEqualTo("invalid");
		assertThat(error(team.han().patch(item("review5", id), edit("", "s", List.of("common"), stale + 1)), 400))
			.isEqualTo("invalid");
		assertThat(error(team.han().patch(item("review5", id), edit("t", "s", List.of("ghost"), stale + 1)), 400))
			.isEqualTo("invalid");
		assertThat(error(team.han().post(item("review5", 999_999) + "/approve", Map.of("updatedAt", stale)), 404))
			.isEqualTo("not_found");
		assertThat(history(id)).containsExactly("create");

		ok(team.han().post(item("review5", id) + "/reject", Map.of("updatedAt", stale + 1)));
		assertThat(error(team.han().post(item("review5", id) + "/approve", Map.of("updatedAt", stale + 1)), 409))
			.isEqualTo("changed");
	}

	@Test
	void 자리가_없거나_빠진_사람은_404이고_CSRF_값이_없으면_바꾸지_못한다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "review6");
		long id = add(team.kim(), "review6", "rule", "브랜치는 기능별로 나눈다");
		Map<String, Object> stamp = at(read(team.han(), "review6", id));
		TestTeam other = TestTeam.make(this.port, "review7");
		long elsewhere = add(other.kim(), "review7", "rule", "다른 프로젝트의 규칙");
		List<Browser> outsiders = List.of(TestTeam.join(this.port, other.boss(), "review7", "park@garlic.test", "approver"),
				TestTeam.join(this.port, other.boss(), "review7", "choi@garlic.test", "member"));

		for (Browser outsider : outsiders) {
			assertThat(error(outsider.get(reviews("review6")), 404)).isEqualTo("not_found");
			assertThat(error(outsider.post(item("review6", id) + "/approve", stamp), 404)).isEqualTo("not_found");
			assertThat(error(outsider.post(item("review6", id) + "/reject", stamp), 404)).isEqualTo("not_found");
			assertThat(error(outsider.patch(item("review6", id), edit("t", "s", List.of("common"),
					(long) stamp.get("updatedAt"))), 404)).isEqualTo("not_found");
		}
		assertThat(error(team.han().post(item("review6", elsewhere) + "/approve",
				at(read(other.han(), "review7", elsewhere))), 404)).isEqualTo("not_found");

		long seat = this.jdbc.queryForObject("SELECT id FROM project_people WHERE project = 'review6' AND name = 'han'",
				Long.class);
		this.people.leave("review6", seat, "boss", System.currentTimeMillis());
		assertThat(error(team.han().get(reviews("review6")), 404)).isEqualTo("not_found");
		assertThat(error(team.han().post(item("review6", id) + "/approve", stamp), 404)).isEqualTo("not_found");

		assertThat(error(team.boss().postWith(item("review6", id) + "/approve", stamp, team.boss().origin(), null), 403))
			.isEqualTo("csrf");
		assertThat(error(team.boss().postWith(item("review6", id) + "/approve", stamp, "http://evil.test",
				team.boss().csrf), 403)).isEqualTo("csrf");
		assertThat(this.jdbc.queryForObject("SELECT status FROM items WHERE id = ?", String.class, id)).isEqualTo("review");
		assertThat(this.jdbc.queryForObject("SELECT status FROM items WHERE id = ?", String.class, elsewhere))
			.isEqualTo("review");
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await(30, TimeUnit.SECONDS);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private long add(Browser author, String key, String kind, String title) throws Exception {
		Map<String, Object> body = new HashMap<>();
		body.put("kind", kind);
		body.put("title", title);
		body.put("summary", "요약");
		body.put("body", "");
		body.put("reason", "");
		body.put("roles", List.of("common"));
		return ok(author.post("/api/projects/" + key + "/items", body)).get("id").asLong();
	}

	private long proposal(String key, String title, Long replaces) {
		long now = System.currentTimeMillis();
		this.jdbc.update("INSERT INTO items(project,title,kind,status,summary,body,reason,author,via,created_at,"
				+ "updated_at,updated_by,updated_via,replaces) VALUES (?,?,'contract','review','요약','','이유','kim','agent',?,?,"
				+ "'kim','agent',?)", key, title, now, now, replaces);
		long id = this.jdbc.queryForObject("SELECT id FROM items WHERE project = ? AND title = ? AND status = 'review'",
				Long.class, key, title);
		this.jdbc.update(ItemRepository.HISTORY, "create", id);
		return id;
	}

	private JsonNode read(Browser reader, String key, long id) throws Exception {
		return ok(reader.get(item(key, id)));
	}

	private static String reviews(String key) {
		return "/api/projects/" + key + "/reviews";
	}

	private static String item(String key, long id) {
		return "/api/projects/" + key + "/items/" + id;
	}

	private static Map<String, Object> at(JsonNode item) {
		Map<String, Object> body = new HashMap<>();
		body.put("updatedAt", item.get("updatedAt").asLong());
		return body;
	}

	private static Map<String, Object> edit(String title, String summary, List<String> roles, long updatedAt) {
		return Map.of("title", title, "summary", summary, "roles", roles, "updatedAt", updatedAt);
	}

	private List<String> history(long item) {
		return this.jdbc.queryForList("SELECT `change` FROM item_history WHERE item_id = ? ORDER BY id", String.class,
				item);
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
