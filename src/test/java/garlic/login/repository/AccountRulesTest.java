package garlic.login.repository;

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
class AccountRulesTest {

	private static final String USER = "INSERT INTO users(email,name,created_at,updated_at) VALUES (?,?,?,?)";

	private static final String GOOGLE = "INSERT INTO user_google_accounts(user_id,google_sub,created_at) VALUES (?,?,?)";

	private static final String SESSION = "INSERT INTO login_sessions(user_id,token_hash,created_at,expires_at) VALUES (?,?,?,?)";

	private static final String SEAT = "INSERT INTO project_people(project,user_id,name,role,created_by,created_at,updated_by,updated_at) "
			+ "VALUES (?,?,?,?,'test',?,'test',?)";

	private static final String TOKEN = "INSERT INTO members(project,name,kind,token_hash,created_by,created_at,user_id) "
			+ "VALUES (?,?,?,?,'test',?,?)";

	private static final String INVITE = "INSERT INTO invites(project,email,role,name,token_hash,created_by_user,created_at,expires_at) "
			+ "VALUES (?,?,?,?,?,?,?,?)";

	private static final long DAY = 24 * 3600 * 1000L;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.useSplitAccounts(registry);
	}

	@Autowired
	private DataSource dataSource;

	private SqlScript s;

	private long t = System.currentTimeMillis();

	private long kim;

	private long lee;

	private long han;

	@TestFactory
	List<DynamicTest> 계정과_자리의_규칙() throws SQLException {
		try (SqlScript script = new SqlScript(this.dataSource)) {
			this.s = script;
			this.s.newProject("game", "게임 프로젝트", "_template", "lead", this::tick);
			계정();
			세션();
			공간();
			자리();
			토큰을_사람에게_잇기();
			초대();
			return this.s.tests(57);
		}
	}

	private void 계정() {
		this.s.pass("계정 만들기", USER, "kim@garlic.test", "김", tick(), tick());
		this.kim = user("kim@garlic.test");
		this.s.pass("계정에 구글 계정 잇기", GOOGLE, this.kim, "test-sub-kim", tick());
		this.s.pass("다른 계정", USER, "lee@garlic.test", "이", tick(), tick());
		this.lee = user("lee@garlic.test");
		this.s.pass("다른 계정에 구글 계정 잇기", GOOGLE, this.lee, "test-sub-lee", tick());
		this.s.pass("셋째 계정", USER, "han@garlic.test", "한", tick(), tick());
		this.han = user("han@garlic.test");
		this.s.reject("같은 구글 계정을 두 계정에 잇기 거절", GOOGLE, this.han, "test-sub-kim", tick());
		this.s.reject("한 계정에 구글 계정 둘 거절", GOOGLE, this.kim, "test-sub-kim-2", tick());
		this.s.reject("없는 계정에 구글 계정 잇기 거절", GOOGLE, 999_999_999L, "test-sub-nobody", tick());
		this.s.reject("같은 메일 두 계정 거절", USER, "kim@garlic.test", "김", tick(), tick());
		this.s.pass("메일과 이름은 바뀐다", "UPDATE users SET email='kim@garlic.dev', name='김가' WHERE id=?", this.kim);
		this.s.reject("users에는 구글 계정 열이 없다", "UPDATE users SET google_sub='test-sub-other' WHERE id=?", this.kim);
		this.s.reject("구글 계정 바꿔 달기 거절",
				"UPDATE user_google_accounts SET google_sub='test-sub-other' WHERE user_id=?", this.kim);
		this.s.reject("구글 계정을 다른 계정으로 옮기기 거절", "UPDATE user_google_accounts SET user_id=? WHERE user_id=?",
				this.han, this.kim);
		this.s.pass("넷째 계정", USER, "park@garlic.test", "박", tick(), tick());
		long park = user("park@garlic.test");
		this.s.pass("넷째 계정에 구글 계정 잇기", GOOGLE, park, "test-sub-park", tick());
		this.s.reject("이름을 남긴 채 메일만 비우기 거절", "UPDATE users SET email=NULL WHERE id=?", park);
		this.s.pass("탈퇴하면 구글 계정 연결을 지운다", "DELETE FROM user_google_accounts WHERE user_id=?", park);
		this.s.pass("탈퇴하면 메일과 이름을 같이 비운다", "UPDATE users SET email=NULL, name='' WHERE id=?", park);
		this.s.pass("탈퇴한 사람의 메일로 새 계정", USER, "park@garlic.test", "박", tick(), tick());
		this.s.pass("탈퇴한 사람의 구글 계정을 새 계정에 잇기", GOOGLE, user("park@garlic.test"), "test-sub-park", tick());
		this.s.reject("계정 삭제 거절", "DELETE FROM users WHERE id=?", this.kim);
	}

	private void 세션() {
		long now = tick();
		this.s.pass("세션 만들기", SESSION, this.kim, hash('1'), now, now + 7 * DAY);
		this.s.reject("해시가 아닌 세션 값 거절", SESSION, this.kim, "plain-session-value", now, now + DAY);
		this.s.reject("같은 세션 값 두 번 거절", SESSION, this.lee, hash('1'), now, now + DAY);
		this.s.pass("로그아웃", "UPDATE login_sessions SET ended_at=? WHERE token_hash=?", tick(), hash('1'));
		this.s.reject("세션 지우기 거절", "DELETE FROM login_sessions WHERE token_hash=?", hash('1'));
		this.s.pass("다른 세션", SESSION, this.kim, hash('3'), now, now + DAY);
		this.s.reject("세션의 기한 늘리기 거절", "UPDATE login_sessions SET expires_at=expires_at+1000 WHERE token_hash=?", hash('3'));
	}

	private void 공간() {
		this.s.pass("개인 공간", "INSERT INTO spaces(kind,name,owner_user_id,created_at) VALUES ('personal','개인 공간',?,?)",
				this.kim, tick());
		this.s.reject("한 사람의 개인 공간 둘 거절",
				"INSERT INTO spaces(kind,name,owner_user_id,created_at) VALUES ('personal','또',?,?)", this.kim, tick());
		this.s.reject("주인 없는 개인 공간 거절",
				"INSERT INTO spaces(kind,name,owner_user_id,created_at) VALUES ('personal','x',NULL,?)", tick());
		this.s.reject("공간 삭제 거절", "DELETE FROM spaces WHERE owner_user_id=?", this.kim);
	}

	private void 자리() {
		this.s.pass("주인 자리", SEAT, "game", this.kim, "kim", "owner", tick(), tick());
		this.s.reject("주인 둘 거절", SEAT, "game", this.lee, "lee", "owner", tick(), tick());
		this.s.pass("승인자 자리", SEAT, "game", this.lee, "lee", "approver", tick(), tick());
		this.s.reject("같은 사람 두 자리 거절", SEAT, "game", this.lee, "lee2", "member", tick(), tick());
		this.s.reject("같은 이름 두 사람 거절", SEAT, "game", this.han, "lee", "member", tick(), tick());
		this.s.reject("없는 자리 거절", SEAT, "game", this.han, "han", "admin", tick(), tick());
		this.s.reject("자리의 이름 바꾸기 거절", "UPDATE project_people SET name='kimchi' WHERE project='game' AND user_id=?", this.kim);
		this.s.reject("자리의 사람 바꾸기 거절", "UPDATE project_people SET user_id=? WHERE project='game' AND name='lee'", this.han);
		this.s.reject("자리 삭제 거절", "DELETE FROM project_people WHERE project='game' AND user_id=?", this.lee);
	}

	private void 토큰을_사람에게_잇기() {
		this.s.pass("옛 에이전트용 토큰", TOKEN, "game", "park", "member", hash('4'), tick(), null);
		this.s.reject("옛 토큰은 한 이름에 하나", TOKEN, "game", "park", "member", hash('5'), tick(), null);
		this.s.pass("내 자리 이름으로 첫 토큰", TOKEN, "game", "lee", "member", hash('7'), tick(), this.lee);
		this.s.pass("내 자리 이름으로 둘째 토큰(컴퓨터마다)", TOKEN, "game", "lee", "member", hash('8'), tick(), this.lee);
		this.s.pass("옛 토큰을 사람에게 잇기", "UPDATE members SET user_id=? WHERE project='game' AND name='park'", this.han);
		this.s.pass("이은 뒤에는 그 이름으로 자리", SEAT, "game", this.han, "park", "member", tick(), tick());
		this.s.reject("이름표 바꾸기 거절", "UPDATE members SET label='x' WHERE project='game' AND name='lee'");
	}

	private void 초대() {
		long now = tick();
		this.s.pass("초대", INVITE, "game", "new@garlic.test", "member", null, hash('9'), this.kim, now, now + 7 * DAY);
		this.s.reject("같은 메일 열린 초대 둘 거절", INVITE, "game", "new@garlic.test", "approver", null, hash('a'), this.kim, now,
				now + 7 * DAY);
		this.s.reject("같은 링크 값 두 번 거절", INVITE, "game", "other@garlic.test", "member", null, hash('9'), this.kim, now,
				now + 7 * DAY);
		this.s.reject("화면에서 주인 자리 초대 거절", INVITE, "game", "boss@garlic.test", "owner", null, hash('b'), this.kim, now,
				now + 7 * DAY);
		this.s.pass("서버 명령의 주인 자리 초대", INVITE, "game", "kim@garlic.dev", "owner", "kim", hash('c'), null, now, now + 7 * DAY);
		this.s.pass("취소", "UPDATE invites SET status='canceled', ended_at=? WHERE token_hash=?", tick(), hash('9'));
		long old = tick();
		this.s.pass("기한이 지난 초대", INVITE, "game", "han@garlic.test", "member", null, hash('d'), this.kim, old - 2 * DAY, old - DAY);
		this.s.reject("초대 삭제 거절", "DELETE FROM invites WHERE token_hash=?", hash('d'));
		this.s.pass("초대한 메일의 계정이 수락", "UPDATE invites SET status='accepted', ended_at=?, ended_by_user=? WHERE token_hash=?",
				tick(), this.kim, hash('c'));
	}

	private long user(String email) {
		return this.s.number("SELECT id FROM users WHERE email=?", email);
	}

	private static String hash(char letter) {
		return String.valueOf(letter).repeat(64);
	}

	private long tick() {
		return ++this.t;
	}

}
