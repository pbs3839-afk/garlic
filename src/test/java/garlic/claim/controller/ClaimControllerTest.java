package garlic.claim.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

import garlic.TestDb;
import garlic.TestTeam;
import garlic.login.controller.Browser;
import garlic.member.repository.SeatRepository;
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
class ClaimControllerTest {

	private static final long H = 3_600_000L;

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

	@Test
	void 팀원도_살아_있는_표시를_읽고_답은_승인자와_같다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "hclaims1");
		TestTeam.make(this.port, "hclaims2");
		long now = System.currentTimeMillis();
		long live = claim("hclaims1", "kim", "feat/order-api", now - H, now + H);
		this.jdbc.update("INSERT INTO work_claim_areas(claim_id, path) VALUES (?, ?), (?, ?)", live, "src/server/order",
				live, "docs/order.md");
		long expired = claim("hclaims1", "lee", "feat/old", now - 5 * H, now + H);
		this.jdbc.update("UPDATE work_claims SET expires_at = ? WHERE id = ?", now - H, expired);
		long elsewhere = claim("hclaims2", "kim", "feat/other", now - H, now + H);

		JsonNode mine = ok(team.kim().get(claims("hclaims1")));
		assertThat(ids(mine)).containsExactly(live).doesNotContain(expired, elsewhere);
		JsonNode row = mine.get("items").get(0);
		assertThat(row.get("owner").asString()).isEqualTo("kim");
		assertThat(row.get("role").asString()).isEqualTo("backend");
		assertThat(row.get("areas").valueStream().map(JsonNode::asString).toList())
			.containsExactly("docs/order.md", "src/server/order");

		assertThat(ok(team.han().get(claims("hclaims1")))).isEqualTo(mine);
	}

	@Test
	void 승인자와_주인만_강제로_풀고_푼_자리의_이름이_남는다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "hclaims3");
		TestTeam.make(this.port, "hclaims4");
		long now = System.currentTimeMillis();
		long first = claim("hclaims3", "kim", "feat/first", now - H, now + H);
		long second = claim("hclaims3", "lee", "feat/second", now - H, now + H);
		long third = claim("hclaims3", "lee", "feat/third", now - H, now + H);
		long elsewhere = claim("hclaims4", "kim", "feat/elsewhere", now - H, now + H);

		assertThat(error(team.kim().post(release("hclaims3", first), null), 403)).isEqualTo("approver_only");
		assertThat(error(team.lee().post(release("hclaims3", 999_999), null), 403)).isEqualTo("approver_only");
		assertThat(status(first)).isEqualTo("active");

		JsonNode released = ok(team.han().post(release("hclaims3", first), null));
		assertThat(released.propertyNames()).containsExactly("id", "status");
		assertThat(released.get("id").asLong()).isEqualTo(first);
		assertThat(released.get("status").asString()).isEqualTo("released");
		assertThat(this.jdbc.queryForMap("SELECT status, released_by, release_reason FROM work_claims WHERE id = ?", first))
			.containsEntry("status", "released")
			.containsEntry("released_by", "han")
			.containsEntry("release_reason", "forced");
		assertThat(ids(ok(team.kim().get(claims("hclaims3"))))).doesNotContain(first);
		assertThat(error(team.han().post(release("hclaims3", first), null), 409)).isEqualTo("released_already");

		ok(team.boss().post(release("hclaims3", second), Map.of()));
		assertThat(this.jdbc.queryForObject("SELECT released_by FROM work_claims WHERE id = ?", String.class, second))
			.isEqualTo("boss");
		ok(team.han().post(release("hclaims3", third), null));
		assertThat(ids(ok(team.kim().get(claims("hclaims3"))))).isEmpty();

		assertThat(error(team.han().post(release("hclaims3", elsewhere), null), 404)).isEqualTo("not_found");
		assertThat(error(team.han().post(release("hclaims3", 999_999), null), 404)).isEqualTo("not_found");
		assertThat(status(elsewhere)).isEqualTo("active");
	}

	@Test
	void 자리가_없거나_빠진_사람은_404이고_CSRF_값이_없으면_풀지_못한다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "hclaims5");
		TestTeam other = TestTeam.make(this.port, "hclaims6");
		Browser outsider = TestTeam.join(this.port, other.boss(), "hclaims6", "park@garlic.test", "approver");
		long now = System.currentTimeMillis();
		long live = claim("hclaims5", "kim", "feat/live", now - H, now + H);

		assertThat(error(outsider.get(claims("hclaims5")), 404)).isEqualTo("not_found");
		assertThat(error(outsider.post(release("hclaims5", live), null), 404)).isEqualTo("not_found");

		assertThat(error(team.han().postWith(release("hclaims5", live), null, team.han().origin(), null), 403))
			.isEqualTo("csrf");
		assertThat(error(team.han().postWith(release("hclaims5", live), null, "http://evil.test", team.han().csrf), 403))
			.isEqualTo("csrf");
		assertThat(status(live)).isEqualTo("active");

		long seat = this.jdbc.queryForObject("SELECT id FROM project_people WHERE project = 'hclaims5' AND name = 'han'",
				Long.class);
		this.people.leave("hclaims5", seat, "boss", System.currentTimeMillis());
		assertThat(error(team.han().get(claims("hclaims5")), 404)).isEqualTo("not_found");
		assertThat(error(team.han().post(release("hclaims5", live), null), 404)).isEqualTo("not_found");
		assertThat(status(live)).isEqualTo("active");
	}

	private long claim(String project, String author, String branch, long createdAt, long expiresAt) {
		this.jdbc.update("INSERT INTO work_claims(project,author,agent_role,branch,summary,created_at,expires_at) "
				+ "VALUES (?,?,'backend',?,'시험용 표시',?,?)", project, author, branch, createdAt, expiresAt);
		return this.jdbc.queryForObject("SELECT id FROM work_claims WHERE project = ? AND branch = ?", Long.class,
				project, branch);
	}

	private String status(long claim) {
		return this.jdbc.queryForObject("SELECT status FROM work_claims WHERE id = ?", String.class, claim);
	}

	private static String claims(String key) {
		return "/api/projects/" + key + "/claims";
	}

	private static String release(String key, long id) {
		return claims(key) + "/" + id + "/release";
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
