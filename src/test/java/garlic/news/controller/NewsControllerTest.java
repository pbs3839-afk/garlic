package garlic.news.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import javax.sql.DataSource;

import garlic.McpTestClient;
import garlic.TestDb;
import garlic.item.dto.NewItemDto;
import garlic.item.repository.ItemRepository;
import garlic.news.service.NewsService;
import garlic.task.repository.TaskRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = "garlic.tokens=kim:test-token-kim:news|news2|news3|news4,lee:test-token-lee:news2")
class NewsControllerTest {

	private static final String KIM = "test-token-kim";

	private static final long DAY = 24 * 3600 * 1000L;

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
	private TaskRepository tasks;

	@Autowired
	private ItemRepository items;

	private final JsonMapper json = JsonMapper.builder().build();

	private McpTestClient client;

	@BeforeEach
	void 프로젝트를_만든다() {
		for (String key : List.of("news", "news2", "news3", "news4")) {
			if (this.jdbc.queryForObject("SELECT count(*) FROM projects WHERE `key` = ?", Long.class, key) == 0) {
				TestDb.newProject(this.dataSource, key, key + " 프로젝트");
			}
		}
		this.client = new McpTestClient(this.port);
	}

	private JsonNode news(String project, String token, Long since) throws Exception {
		var response = this.client.postTo("/p/" + project + "/claims/news", token,
				(since == null) ? "{}" : "{\"since\":" + since + "}");
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return this.json.readTree(response.body());
	}

	private List<String> lines(JsonNode news) {
		return news.get("lines").valueStream().map(JsonNode::asString).toList();
	}

	@Test
	void 처음_부르면_지난_일은_주지_않고_지금_시각만_준다() throws Exception {
		this.tasks.insert("news", "옛 할 일", "", "backend", null, null, "kim", "human", null, System.currentTimeMillis() - 1000);
		JsonNode first = news("news", KIM, null);
		assertThat(lines(first)).isEmpty();
		assertThat(first.get("now").asLong()).isPositive();
	}

	@Test
	void 그_뒤에_생긴_할_일과_승인과_반려를_오래된_것부터_준다() throws Exception {
		this.jdbc.update("INSERT INTO users(email,name,created_at,updated_at) VALUES ('news-kim@garlic.test','김',1,1)");
		long user = this.jdbc.queryForObject("SELECT id FROM users WHERE email = 'news-kim@garlic.test'", Long.class);
		this.jdbc.update("INSERT INTO project_people(project,user_id,name,role,created_by,created_at,updated_by,updated_at) "
				+ "VALUES ('news',?,'kim','owner','test',1,'test',1)", user);
		long since = news("news", KIM, null).get("now").asLong();
		Thread.sleep(5);
		long now = System.currentTimeMillis();
		long task = this.tasks.insert("news", "로그인 화면", "", "frontend", null, null, "kim", "human", null, now);
		assertThat(this.tasks.take("news", task, "kim", null, now, now + 1)).isEqualTo(1);
		long approved = this.items.insert(new NewItemDto("news", "목록은 20건씩", "contract", "review", "요약", "", null,
				"kim", null, List.of("backend"), now + 2));
		long rejected = this.items.insert(new NewItemDto("news", "목록은 50건씩", "contract", "review", "요약", "", null,
				"kim", null, List.of("backend"), now + 3));
		assertThat(this.items.approve("news", approved, now + 2, "boss", now + 4)).isEqualTo(1);
		assertThat(this.items.reject("news", rejected, now + 3, "boss", now + 5)).isEqualTo(1);
		Thread.sleep(10);

		JsonNode news = news("news", KIM, since);
		assertThat(lines(news)).containsExactly("할 일(#" + task + ") 새로 생김, 파트 frontend(kim): 로그인 화면",
				"할 일(#" + task + ") 가져감(kim): 로그인 화면", "항목(#" + approved + ") 승인됨(boss): 목록은 20건씩",
				"항목(#" + rejected + ") 반려됨(boss): 목록은 50건씩");
		assertThat(news.get("more").asInt()).isZero();
		assertThat(lines(news("news", KIM, news.get("now").asLong()))).isEmpty();
	}

	@Test
	void 많으면_정한_줄_수까지만_주고_남은_건수를_적는다() throws Exception {
		long since = news("news2", KIM, null).get("now").asLong();
		Thread.sleep(5);
		long now = System.currentTimeMillis();
		for (int i = 0; i < NewsService.MAX + 3; i++) {
			this.tasks.insert("news2", "할 일 " + i, "", null, null, null, "kim", "human", null, now + i);
		}
		Thread.sleep(30);
		JsonNode news = news("news2", KIM, since);
		assertThat(lines(news)).hasSize(NewsService.MAX);
		assertThat(lines(news).get(0)).endsWith("할 일 3");
		assertThat(lines(news).get(NewsService.MAX - 1)).endsWith("할 일 " + (NewsService.MAX + 2));
		assertThat(news.get("more").asInt()).isEqualTo(3);
	}

	@Test
	void 적은_사람이_스스로_거둔_항목은_반려가_아니라_거둠으로_알린다() throws Exception {
		long since = news("news", KIM, null).get("now").asLong();
		Thread.sleep(5);
		long now = System.currentTimeMillis();
		long withdrawn = this.items.insert(new NewItemDto("news", "거둘 제안", "contract", "review", "요약", "", null,
				"kim", null, List.of("backend"), now));
		long rejected = this.items.insert(new NewItemDto("news", "반려될 제안", "contract", "review", "요약", "", null,
				"kim", null, List.of("backend"), now + 1));
		assertThat(this.items.retireByHuman("news", withdrawn, now, "kim", now + 2)).isEqualTo(1);
		assertThat(this.items.retireByHuman("news", rejected, now + 1, "boss", now + 3)).isEqualTo(1);
		Thread.sleep(10);

		assertThat(lines(news("news", KIM, since))).containsExactly("항목(#" + withdrawn + ") 거둠(kim): 거둘 제안",
				"항목(#" + rejected + ") 반려됨(boss): 반려될 제안");
	}

	/** 바뀐 시각은 잠금을 기다리기 전에 잰다. 그 사이에 물은 훅은 그 소식을 다음에 받아야 하고, 한 번만 받아야 한다. */
	@Test
	void 지난번_시각보다_이른_시각으로_늦게_커밋된_소식을_한_번만_준다() throws Exception {
		long now = System.currentTimeMillis();
		this.tasks.insert("news4", "이미 있던 할 일", "", null, null, null, "kim", "human", null, now - 1_000);
		JsonNode first = news("news4", KIM, null);

		// 늦게 들어온 것이 없으면 앞의 것을 다시 알리지 않는다
		JsonNode second = again("news4", first);
		assertThat(lines(second)).isEmpty();

		this.tasks.insert("news4", "늦게 커밋된 할 일", "", null, null, null, "kim", "human", null, now - 500);
		JsonNode third = again("news4", second);
		assertThat(lines(third)).singleElement().asString().endsWith("늦게 커밋된 할 일");
		assertThat(third.get("more").asInt()).isZero();
		assertThat(lines(again("news4", third))).isEmpty();
		// seen을 보내지 않는 옛 훅에는 되풀이해 알리지 않는다
		assertThat(lines(news("news4", KIM, second.get("now").asLong()))).isEmpty();
	}

	/** 훅처럼 앞 답의 now와 seen을 그대로 돌려보낸다. */
	private JsonNode again(String project, JsonNode last) throws Exception {
		Thread.sleep(5);
		var response = this.client.postTo("/p/" + project + "/claims/news", KIM,
				"{\"since\":" + last.get("now") + ",\"seen\":" + last.get("seen") + "}");
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return this.json.readTree(response.body());
	}

	@Test
	void 아주_옛_since를_보내도_지난_7일_것만_본다() throws Exception {
		long now = System.currentTimeMillis();
		this.tasks.insert("news3", "여드레 전 할 일", "", null, null, null, "kim", "human", null, now - 8 * DAY);
		this.tasks.insert("news3", "엿새 전 할 일", "", null, null, null, "kim", "human", null, now - 6 * DAY);

		JsonNode news = news("news3", KIM, now - 30 * DAY);
		assertThat(lines(news)).hasSize(1).first().asString().endsWith("엿새 전 할 일");
		assertThat(news.get("more").asInt()).isZero();
	}

	@Test
	void 토큰이_있어야_열리고_다른_프로젝트는_열지_못한다() throws Exception {
		assertThat(this.client.postTo("/p/news/claims/news", null, "{}").statusCode()).isEqualTo(401);
		assertThat(this.client.postTo("/p/news/claims/news", "test-token-lee", "{}").statusCode()).isEqualTo(403);
	}

}
