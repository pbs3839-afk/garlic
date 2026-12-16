package garlic.item.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.persistence.EntityManagerFactory;

import garlic.TestDb;
import garlic.TestTeam;
import garlic.login.controller.Browser;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** 승인 대기 목록은 항목이 늘어도 쿼리 수가 늘지 않는다(N+1이 아니다). */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = { "garlic.login.fake=true", "garlic.auth.limit.max-failures=0",
				"spring.jpa.properties.hibernate.generate_statistics=true" })
class ApprovalReviewsQueryCountTest {

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private EntityManagerFactory entities;

	@Test
	void 승인_대기가_2건이든_10건이든_목록을_읽는_쿼리_수가_같다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "reviewq");
		long old = add(team.han(), "term", "첫 규칙");
		proposal("바꾼 규칙 0", old);
		add(team.kim(), "rule", "대기 0");
		long few = queries(team, 2);

		for (int i = 1; i <= 4; i++) {
			proposal("바꾼 규칙 " + i, add(team.han(), "term", "옛 규칙 " + i));
			add(team.kim(), "rule", "대기 " + i);
		}
		long many = queries(team, 10);

		assertThat(many).isEqualTo(few);
	}

	private long queries(TestTeam team, int waiting) throws Exception {
		Statistics stats = this.entities.unwrap(SessionFactory.class).getStatistics();
		stats.clear();
		HttpResponse<String> response = team.kim().get("/api/projects/reviewq/reviews");
		long count = stats.getPrepareStatementCount();
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		JsonNode body = new Browser(this.port).json(response);
		assertThat(body.get("items").size()).isEqualTo(waiting);
		return count;
	}

	private long add(Browser author, String kind, String title) throws Exception {
		Map<String, Object> body = new HashMap<>();
		body.put("kind", kind);
		body.put("title", title);
		body.put("summary", "요약");
		body.put("body", "");
		body.put("reason", "");
		body.put("roles", List.of("common"));
		HttpResponse<String> response = author.post("/api/projects/reviewq/items", body);
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return new Browser(this.port).json(response).get("id").asLong();
	}

	private void proposal(String title, long replaces) {
		long now = System.currentTimeMillis();
		this.jdbc.update("INSERT INTO items(project,title,kind,status,summary,body,reason,author,via,created_at,"
				+ "updated_at,updated_by,updated_via,replaces) VALUES ('reviewq',?,'contract','review','요약','','이유',"
				+ "'kim','agent',?,?,'kim','agent',?)", title, now, now, replaces);
	}

}
