package garlic.project.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.text.Normalizer;
import java.time.Clock;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import garlic.TestDb;
import garlic.auth.Tokens;
import garlic.project.repository.ProjectSql;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest
class OwnerCommandTest {

	private static final Pattern LINK = Pattern.compile("/invite/([A-Za-z0-9_-]{43})");

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Autowired
	private DataSource dataSource;

	@Autowired
	private JdbcTemplate jdbc;

	private String out;

	private String err;

	@Test
	void 프로젝트가_없으면_만들고_주인_자리_초대_링크를_한_번_보여_준다() throws Exception {
		OwnerCommand.publicUrl = () -> "https://garlic.test/";

		int code = run("owner", "--project", "o1", "--label", "첫 프로젝트", "--email", "Kim@Garlic.test");

		assertThat(code).as(this.err).isZero();
		assertThat(this.out).contains("프로젝트 o1(첫 프로젝트)를 만들었다.").contains("지금 한 번만 보여 준다")
			.contains("https://garlic.test/invite/");
		String link = link();
		assertThat(count("SELECT count(*) FROM roles WHERE project='o1'")).isEqualTo(7);
		assertThat(count("SELECT count(*) FROM kinds WHERE project='o1'")).isEqualTo(6);
		assertThat(this.jdbc.queryForMap("SELECT email, role, name, status, token_hash FROM invites WHERE project='o1'"))
			.containsEntry("email", "kim@garlic.test")
			.containsEntry("role", "owner")
			.containsEntry("name", null)
			.containsEntry("status", "pending")
			.containsEntry("token_hash", Tokens.hash(link));
		assertThat(this.out).doesNotContain(Tokens.hash(link)).doesNotContain("garlic_o_");
		assertThat(count("SELECT count(*) FROM members WHERE project='o1'")).isZero();
	}

	@Test
	void 같은_메일로_다시_돌리면_열린_초대를_취소하고_새로_만든다() throws Exception {
		OwnerCommand.publicUrl = () -> "";
		run("owner", "--project", "o2", "--label", "둘째", "--email", "kim@garlic.test");
		String first = link();

		assertThat(run("owner", "--project", "o2", "--email", "kim@garlic.test")).as(this.err).isZero();

		assertThat(this.out).contains("같은 메일의 열려 있던 초대를 취소했다.").contains("(서버 주소)/invite/");
		assertThat(link()).isNotEqualTo(first);
		assertThat(this.jdbc.queryForList("SELECT status FROM invites WHERE project='o2' ORDER BY id", String.class))
			.containsExactly("canceled", "pending");
	}

	@Test
	void name은_옛_이름으로_적고_같은_글자를_다르게_적은_이름은_한_가지로_맞춘다() throws Exception {
		String decomposed = Normalizer.normalize("김", Normalizer.Form.NFD);
		assertThat(decomposed).isNotEqualTo("김");

		assertThat(run("owner", "--project", "o9", "--label", "아홉째", "--email", "kim@garlic.test", "--name", decomposed))
			.as(this.err)
			.isZero();

		assertThat(this.jdbc.queryForObject("SELECT name FROM invites WHERE project='o9'", String.class)).isEqualTo("김");
		assertThat(this.out).contains("수락하면 김 이름의 옛 토큰과 기록이 그 사람에게 이어진다.");
	}

	@Test
	void 잘못_부르면_이유를_알려_주고_아무것도_바꾸지_않는다() throws Exception {
		assertThat(run("owner", "--project", "o5", "--email", "kim@garlic.test")).isEqualTo(2);
		assertThat(this.err).contains("프로젝트 'o5'가 없다. 새로 만들려면 --label에 프로젝트 이름을 적는다.")
			.contains("아무것도 바꾸지 않았다.");

		assertThat(run("owner", "--project", "O5!", "--label", "x", "--email", "kim@garlic.test")).isEqualTo(2);
		assertThat(this.err).contains("프로젝트 키가 형식에 맞지 않아요.");
		assertThat(run("owner", "--project", "o5", "--label", "x", "--email", "kim@garlic.test", "--name", "kim lee"))
			.isEqualTo(2);
		assertThat(this.err).contains("이름에 쓸 수 없는 글자가 있어요.");
		assertThat(run("owner", "--project", "o5", "--label", "x", "--email", "kim@garlic.test", "--name", "server"))
			.isEqualTo(2);
		assertThat(this.err).contains("서버가 쓰는 이름이에요(server).");
		assertThat(run("owner", "--project", "o5", "--label", "x", "--email", "kim@garlic.test", "--from", "nope"))
			.isEqualTo(2);
		assertThat(this.err).contains("복사해 올 프로젝트 'nope'가 없다.");
		assertThat(run("owner", "--project", "o5", "--label", "x", "--email", "not-mail")).isEqualTo(2);
		assertThat(this.err).contains("메일 모양이 틀렸다.");
		assertThat(run("owner", "--project", "o5", "--email")).isEqualTo(2);
		assertThat(run("owner", "--project", "o5", "--label", "x", "--name", "kim")).isEqualTo(2);
		assertThat(this.err).contains("--project와 --email이 있어야 한다.").contains("쓰는 법:");
		for (String removed : List.of("--revoke-issued", "--revoke-human-tokens", "--drop-all")) {
			assertThat(run("owner", "--project", "o5", "--label", "x", "--email", "kim@garlic.test", removed))
				.isEqualTo(2);
			assertThat(this.err).contains("모르는 옵션이다(" + removed + ").").contains("쓰는 법:");
		}
		assertThat(run("owner", "--project", "_template", "--email", "kim@garlic.test")).isEqualTo(2);

		assertThat(count("SELECT count(*) FROM projects WHERE `key`='o5'")).isZero();
		assertThat(count("SELECT count(*) FROM invites WHERE project='o5'")).isZero();
		assertThat(this.out).doesNotContain("/invite/");
	}

	@Test
	void 이미_있는_프로젝트에_label을_주면_거절하고_빼면_초대만_만든다() throws Exception {
		TestDb.newProject(this.dataSource, "o6", "여섯째");

		assertThat(run("owner", "--project", "o6", "--label", "다른 이름", "--email", "kim@garlic.test")).isEqualTo(2);
		assertThat(this.err).contains("프로젝트 'o6'는 이미 있다(여섯째).");
		assertThat(count("SELECT count(*) FROM invites WHERE project='o6'")).isZero();

		assertThat(run("owner", "--project", "o6", "--email", "kim@garlic.test")).as(this.err).isZero();
		assertThat(this.out).doesNotContain("를 만들었다.");
		assertThat(count("SELECT count(*) FROM invites WHERE project='o6' AND role='owner'")).isEqualTo(1);
	}

	@Test
	void 프로젝트를_만드는_문장은_scripts의_파일과_같다() throws Exception {
		String script = Files.readString(Path.of("scripts/new_project.sql"), StandardCharsets.UTF_8)
			.lines()
			.filter(line -> !line.startsWith("--"))
			.reduce("", (all, line) -> all + " " + line)
			.replaceAll(":[a-z]+", "?");
		List<String> statements = List.of(script.split(";"))
			.stream()
			.map(text -> text.replaceAll("\\s+", " ").trim())
			.filter(text -> !text.isEmpty())
			.toList();

		assertThat(ProjectSql.ALL.stream().map(sql -> sql.replaceAll("\\s+", " ")).toList()).isEqualTo(statements);
	}

	private int run(String... args) throws Exception {
		ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
		ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
		int code;
		try (Connection connection = this.dataSource.getConnection()) {
			code = OwnerCommand.run(args, connection, Clock.systemUTC(), new PrintStream(outBytes, true, StandardCharsets.UTF_8),
					new PrintStream(errBytes, true, StandardCharsets.UTF_8));
		}
		this.out = outBytes.toString(StandardCharsets.UTF_8);
		this.err = errBytes.toString(StandardCharsets.UTF_8);
		return code;
	}

	private String link() {
		Matcher matcher = LINK.matcher(this.out);
		assertThat(matcher.find()).as(this.out + this.err).isTrue();
		String value = matcher.group(1);
		assertThat(matcher.find()).as("링크가 두 번 나왔다").isFalse();
		return value;
	}

	private long count(String sql, Object... args) {
		return this.jdbc.queryForObject(sql, Long.class, args);
	}

}
