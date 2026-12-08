package garlic.project.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.Clock;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import garlic.McpTestClient;
import garlic.TestDb;
import garlic.auth.Tokens;
import garlic.login.controller.Browser;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = { "garlic.login.fake=true", "garlic.auth.limit.max-failures=0" })
class OwnerMigrationTest {

	private static final Pattern LINK = Pattern.compile("/invite/([A-Za-z0-9_-]{43})");

	private static final String LEE_AGENT = "test-token-lee";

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

	private String out;

	private String err;

	@Test
	void 옛_토큰으로_돌던_프로젝트의_주인을_구글_계정으로_옮기고_옛_이름과_에이전트용_토큰을_잇는다() throws Exception {
		TestDb.newProject(this.dataSource, "game", "게임 프로젝트");
		agentToken("game", "lee", LEE_AGENT);

		OwnerCommand.publicUrl = () -> "http://localhost:" + this.port;
		assertThat(run("owner", "--project", "game", "--email", "Lee@Garlic.test", "--name", "lee")).as(this.err).isZero();
		Matcher link = LINK.matcher(this.out);
		assertThat(link.find()).as(this.out).isTrue();
		assertThat(this.out).contains("http://localhost:" + this.port + "/invite/");
		assertThat(this.jdbc.queryForObject("SELECT token_hash FROM invites WHERE project='game'", String.class))
			.isEqualTo(Tokens.hash(link.group(1)));

		Browser lee = new Browser(this.port);
		assertThat(lee.get("/invite/" + link.group(1)).statusCode()).isEqualTo(303);
		assertThat(lee.login("lee@garlic.test", "이", true, "/invite").statusCode()).isEqualTo(302);
		HttpResponse<String> accepted = lee.post("/api/invite/accept", null);
		assertThat(accepted.statusCode()).as(accepted.body()).isEqualTo(200);
		assertThat(lee.json(accepted).get("myRole").asString()).isEqualTo("owner");
		assertThat(this.jdbc.queryForObject("SELECT name FROM project_people WHERE project='game'", String.class))
			.isEqualTo("lee");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM members WHERE project='game' AND name='lee' AND user_id IS NULL",
				Integer.class)).isZero();
		assertThat(lee.json(lee.get("/api/projects/game")).get("myRole").asString()).isEqualTo("owner");
		assertThat(lee.get("/api/projects/game/reviews").statusCode()).isEqualTo(200);
		assertThat(new McpTestClient(this.port).post("game", LEE_AGENT, null, McpTestClient.INITIALIZE).statusCode())
			.isEqualTo(200);

		assertThat(new Browser(this.port).get("/invite/" + link.group(1)).statusCode()).isEqualTo(410);
	}

	@Test
	void 주인_자리_초대를_다른_사람이_수락하면_전_주인은_승인자가_된다() throws Exception {
		TestDb.newProject(this.dataSource, "move", "옮길 프로젝트");
		OwnerCommand.publicUrl = () -> "";
		assertThat(run("owner", "--project", "move", "--email", "first@garlic.test", "--name", "first")).isZero();
		Browser first = new Browser(this.port);
		first.get(path());
		first.login("first@garlic.test", "first", true, "/invite");
		assertThat(first.post("/api/invite/accept", null).statusCode()).isEqualTo(200);

		assertThat(run("owner", "--project", "move", "--email", "second@garlic.test")).isZero();
		assertThat(this.out).contains("(서버 주소)/invite/");
		Browser second = new Browser(this.port);
		second.get(path());
		second.login("second@garlic.test", "second", true, "/invite");
		assertThat(second.post("/api/invite/accept", null).statusCode()).isEqualTo(200);

		assertThat(first.json(first.get("/api/projects/move")).get("myRole").asString()).isEqualTo("approver");
		assertThat(second.json(second.get("/api/projects/move")).get("myRole").asString()).isEqualTo("owner");
	}

	@Test
	void 이름을_잇지_않고_주인을_옮겨도_옛_사람의_에이전트용_토큰은_그대로다() throws Exception {
		TestDb.newProject(this.dataSource, "noname", "이름 없이 옮길 프로젝트");
		agentToken("noname", "old", "test-token-old-noname");
		OwnerCommand.publicUrl = () -> "";
		assertThat(run("owner", "--project", "noname", "--email", "new@garlic.test")).isZero();
		Browser fresh = new Browser(this.port);
		fresh.get(path());
		fresh.login("new@garlic.test", "new", true, "/invite");
		assertThat(fresh.post("/api/invite/accept", null).statusCode()).isEqualTo(200);

		assertThat(new McpTestClient(this.port).post("noname", "test-token-old-noname", null, McpTestClient.INITIALIZE)
			.statusCode()).isEqualTo(200);
		assertThat(fresh.json(fresh.get("/api/projects/noname")).get("myRole").asString()).isEqualTo("owner");
	}

	@Test
	void 없는_프로젝트는_label이_있어야_만든다() throws Exception {
		assertThat(run("owner", "--project", "nothing", "--email", "a@garlic.test")).isEqualTo(2);
		assertThat(this.err).contains("--label");
	}

	private String path() {
		Matcher link = LINK.matcher(this.out);
		assertThat(link.find()).as(this.out).isTrue();
		return "/invite/" + link.group(1);
	}

	private void agentToken(String project, String name, String token) {
		this.jdbc.update("INSERT INTO members(project,name,kind,token_hash,created_by,created_at) VALUES (?,?,'member',?,'server',?)",
				project, name, Tokens.hash(token), System.currentTimeMillis());
	}

	private int run(String... args) throws Exception {
		ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
		ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
		int code;
		try (Connection connection = this.dataSource.getConnection()) {
			code = OwnerCommand.run(args, connection, Clock.systemUTC(),
					new PrintStream(outBytes, true, StandardCharsets.UTF_8),
					new PrintStream(errBytes, true, StandardCharsets.UTF_8));
		}
		this.out = outBytes.toString(StandardCharsets.UTF_8);
		this.err = errBytes.toString(StandardCharsets.UTF_8);
		return code;
	}

}
