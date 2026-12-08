package garlic.member.repository;

import java.sql.SQLException;
import java.util.List;

import javax.sql.DataSource;

import garlic.TestDb;
import garlic.schema.SqlScript;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest
class MemberRulesTest {

	private static final String ISSUE = "INSERT INTO members(project,name,kind,token_hash,created_by,created_at) "
			+ "VALUES (?,?,?,?,?,?)";

	private static final String REVOKE = "UPDATE members SET status='revoked', revoked_by=?, revoked_at=? WHERE id=?";

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.useSplitAccounts(registry);
	}

	@Autowired
	private DataSource dataSource;

	private SqlScript s;

	private long t = System.currentTimeMillis();

	@TestFactory
	List<DynamicTest> 사람과_토큰의_규칙() throws SQLException {
		try (SqlScript script = new SqlScript(this.dataSource)) {
			this.s = script;
			this.s.newProject("game", "게임 프로젝트", "_template", "lead", this::tick);
			this.s.newProject("web", "웹 프로젝트", "_template", "lead", this::tick);
			발급();
			한_사람에_하나씩();
			주인은_하나();
			폐기();
			바꾸지_못하는_것();
			return this.s.tests(25);
		}
	}

	private void 발급() {
		this.s.pass("주인 토큰 발급", ISSUE, "game", "kim", "owner", hash('a'), "server", tick());
		this.s.pass("에이전트용 토큰 발급", ISSUE, "game", "lee", "member", hash('b'), "kim", tick());
		this.s.pass("승인자 토큰 발급", ISSUE, "game", "lee", "approver", hash('c'), "kim", tick());
		this.s.reject("없는 프로젝트 거절", ISSUE, "nope", "lee", "member", hash('d'), "kim", tick());
		this.s.reject("없는 종류 거절", ISSUE, "game", "park", "admin", hash('d'), "kim", tick());
		this.s.reject("해시가 아닌 값 거절(원문 토큰)", ISSUE, "game", "park", "member", "garlic_m_plain-token", "kim",
				tick());
		this.s.reject("대문자가 든 해시 거절", ISSUE, "game", "park", "member", hash('D').toUpperCase(), "kim", tick());
		this.s.reject("같은 프로젝트에 같은 토큰 두 번 거절", ISSUE, "game", "park", "member", hash('b'), "kim", tick());
	}

	private void 한_사람에_하나씩() {
		this.s.reject("한 사람의 살아 있는 에이전트용 토큰은 하나", ISSUE, "game", "lee", "member", hash('e'), "kim", tick());
		this.s.reject("한 사람의 살아 있는 사람용 토큰은 하나", ISSUE, "game", "lee", "approver", hash('e'), "kim", tick());
		this.s.reject("주인은 승인자 토큰을 따로 갖지 못함", ISSUE, "game", "kim", "approver", hash('e'), "kim", tick());
		this.s.pass("주인도 에이전트용 토큰은 따로 가짐", ISSUE, "game", "kim", "member", hash('f'), "kim", tick());
		this.s.pass("다른 프로젝트에서는 같은 이름으로 발급", ISSUE, "web", "lee", "member", hash('g'), "han", tick());
	}

	private void 주인은_하나() {
		this.s.reject("살아 있는 주인이 있으면 주인 발급 거절", ISSUE, "game", "park", "owner", hash('h'), "server", tick());
		this.s.pass("다른 프로젝트의 주인 발급", ISSUE, "web", "han", "owner", hash('h'), "server", tick());
	}

	private void 폐기() {
		long lee = id("game", "lee", "member");
		this.s.reject("누가 폐기했는지 없는 폐기 거절", "UPDATE members SET status='revoked', revoked_at=? WHERE id=?", tick(),
				lee);
		this.s.reject("발급보다 앞선 시각의 폐기 거절", REVOKE, "kim", 1L, lee);
		this.s.pass("폐기", REVOKE, "kim", tick(), lee);
		this.s.pass("폐기한 뒤에는 같은 사람에게 새 토큰 발급", ISSUE, "game", "lee", "member", hash('i'), "kim", tick());
		this.s.reject("폐기한 토큰과 같은 값으로 다시 발급 거절", ISSUE, "game", "park", "member", hash('b'), "kim", tick());
		this.s.pass("전 주인의 토큰 폐기", REVOKE, "server", tick(), id("game", "kim", "owner"));
		this.s.pass("새 주인 발급", ISSUE, "game", "park", "owner", hash('j'), "server", tick());
	}

	private void 바꾸지_못하는_것() {
		long park = id("game", "park", "owner");
		this.s.reject("종류 바꾸기 거절", "UPDATE members SET kind='approver' WHERE id=?", park);
		this.s.reject("토큰 바꿔치기 거절", "UPDATE members SET token_hash=? WHERE id=?", hash('k'), park);
		this.s.reject("삭제 거절", "DELETE FROM members WHERE id=?", park);
	}

	private long id(String project, String name, String kind) {
		return this.s.number("SELECT id FROM members WHERE project=? AND name=? AND kind=? AND status='active'", project,
				name, kind);
	}

	private static String hash(char letter) {
		char hex = "0123456789abcdef".charAt(Character.toLowerCase(letter) % 16);
		String value = String.valueOf(hex).repeat(63) + Integer.toHexString(Character.toLowerCase(letter) % 16);
		return Character.isUpperCase(letter) ? "A" + value.substring(1) : value;
	}

	private long tick() {
		return ++this.t;
	}

}
