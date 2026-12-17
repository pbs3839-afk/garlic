package garlic.claim.repository;

import java.sql.SQLException;
import java.util.List;

import javax.sql.DataSource;

import garlic.TestDb;
import garlic.claim.dto.ClaimDto;
import garlic.schema.SqlScript;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(properties = "garlic.tokens=")
class ClaimRulesTest {

	private static final long H = 3600 * 1000L;

	private static final String CLAIM = "INSERT INTO work_claims(project,author,agent_role,branch,summary,created_at,expires_at) "
			+ "VALUES (?,?,?,?,?,?,?)";

	private static final String AREA = "INSERT INTO work_claim_areas(claim_id,path) VALUES (?,?)";

	private static final String EXTEND = "UPDATE work_claims SET expires_at=? WHERE id=?";

	private static final String HOLDER = "SELECT c.author, a.path FROM work_claim_areas a JOIN work_claims c ON c.id=a.claim_id "
			+ "WHERE c.project=? AND c.status='active' AND c.expires_at>? "
			+ "AND (lower(a.path)=lower(?) OR substr(lower(?),1,char_length(a.path)+1)=concat(lower(a.path),'/'))";

	private static final String FINISHED = "SELECT DISTINCT c.author, c.branch FROM work_claim_areas a JOIN work_claims c ON c.id=a.claim_id "
			+ "WHERE c.project=? AND c.status='released' AND c.release_reason='done' AND c.released_at>? "
			+ "AND ( lower(a.path)=lower(?) " + "OR substr(lower(a.path),1,char_length(?)+1)=concat(lower(?),'/') "
			+ "OR substr(lower(?),1,char_length(a.path)+1)=concat(lower(a.path),'/') )";

	private static final String MINE_EXPIRED = "SELECT c.release_reason FROM work_claim_areas a JOIN work_claims c ON c.id=a.claim_id "
			+ "WHERE c.project=? AND c.author=? AND c.branch=? "
			+ "AND (c.release_reason='expired' OR (c.status='active' AND c.expires_at<=?)) "
			+ "AND (lower(a.path)=lower(?) OR substr(lower(?),1,char_length(a.path)+1)=concat(lower(a.path),'/')) "
			+ "ORDER BY c.id DESC LIMIT 1";

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.useSplitAccounts(registry);
	}

	@Autowired
	private DataSource dataSource;

	@Autowired
	private ClaimRepository claims;

	private SqlScript s;

	private final long now = System.currentTimeMillis();

	private long kim;

	private long lee;

	private long park;

	@TestFactory
	List<DynamicTest> 작업_중_표시_규칙() throws SQLException {
		try (SqlScript script = new SqlScript(this.dataSource)) {
			this.s = script;
			this.s.newProject("game", "게임 프로젝트", "_template", "lead", () -> this.now);
			this.s.newProject("other", "다른 프로젝트", "_template", "lead", () -> this.now);
			this.s.execute("INSERT INTO work_logs(project,author,agent_role,summary,changed,branch,created_at) "
					+ "VALUES ('game','kim','backend','로그인 추가','토큰 검사 넣음','feat/login',?)", this.now);
			등록();
			겹침();
			만료();
			해제();
			지우기와_고치기();
			묶음_등록();
			경로_확인_조회();
			만료된_표시를_둔_채_재등록();
			알려_줄_것();
			return this.s.tests(65);
		}
	}

	private void 등록() {
		this.s.pass("표시 등록", CLAIM, "game", "kim", "backend", "feat/login", "로그인 API 작업", this.now, this.now + 4 * H);
		this.kim = cid("kim", "feat/login");
		this.s.pass("폴더 영역 추가", AREA, this.kim, "src/server/auth");
		this.s.pass("파일 영역 추가", AREA, this.kim, "src/server/session.ts");
		this.s.pass("밑줄 든 영역 추가", AREA, this.kim, "assets/ui_kit");
		this.s.reject("같은 영역 두 번 거절", AREA, this.kim, "src/server/auth");
		this.s.reject("없는 역할 거절", CLAIM, "game", "kim", "ghost", "b1", "s", this.now, this.now + H);
		this.s.reject("없는 프로젝트 거절", CLAIM, "zzz", "kim", "backend", "b1", "s", this.now, this.now + H);
		this.s.reject("요약 201자 거절", CLAIM, "game", "kim", "backend", "b1", "가".repeat(201), this.now, this.now + H);
		this.s.reject("만료가 시작보다 이르면 거절", CLAIM, "game", "kim", "backend", "b1", "s", this.now, this.now - 1);
		this.s.reject("같은 사람 같은 브랜치 표시 두 개 거절", CLAIM, "game", "kim", "backend", "feat/login", "또 등록", this.now,
				this.now + H);
	}

	private void 겹침() {
		this.s.pass("다른 사람 표시 등록", CLAIM, "game", "lee", "frontend", "feat/ui", "화면 작업", this.now, this.now + 4 * H);
		this.lee = cid("lee", "feat/ui");
		// 겹침은 DB가 아니라 claim_area가 ClaimRepository.overlapping으로 막는다(트리거는 0024에서 지웠다).
		this.s.check("겹침: 앞부분만 같은 이름의 폴더는 겹치지 않음", overlapOwner("game", this.lee, "src/server/auth2"), null);
		this.s.check("겹침: 밑줄을 아무 글자로 보지 않음", overlapOwner("game", this.lee, "assets/uixkit"), null);
		this.s.check("겹침: 남의 폴더 안 파일은 겹침", overlapOwner("game", this.lee, "src/server/auth/token.ts"), "kim");
		this.s.check("겹침: 남의 폴더를 품는 상위 폴더도 겹침", overlapOwner("game", this.lee, "SRC/server"), "kim");
		this.s.pass("lee 표시에 영역 추가(src/server/auth2)", AREA, this.lee, "src/server/auth2");
		this.s.pass("lee 표시에 영역 추가(assets/uixkit)", AREA, this.lee, "assets/uixkit");
		this.s.pass("lee 표시에 영역 추가(src/client)", AREA, this.lee, "src/client");
		this.s.pass("같은 사람의 다른 브랜치 표시 등록", CLAIM, "game", "kim", "qa", "feat/test", "테스트 작업", this.now,
				this.now + 4 * H);
		this.s.pass("다른 프로젝트 표시 등록", CLAIM, "other", "lee", "frontend", "feat/ui", "다른 저장소", this.now,
				this.now + 4 * H);
		long leeInOther = cid("lee", "feat/ui", "other");
		this.s.check("겹침: 다른 프로젝트의 같은 경로는 겹치지 않음", overlapOwner("other", leeInOther, "src/server/auth"), null);
		this.s.pass("다른 프로젝트 표시에 영역 추가", AREA, leeInOther, "src/server/auth");
	}

	private void 만료() {
		this.s.pass("만료될 표시 등록", CLAIM, "game", "park", "docs", "docs/readme", "문서 작업", this.now - 5 * H,
				this.now + H);
		this.park = cid("park", "docs/readme");
		this.s.pass("만료될 표시에 영역 추가", AREA, this.park, "docs/manual");
		this.s.pass("살아 있는 표시 연장", EXTEND, this.now + 2 * H, this.park);
		this.s.pass("만료 시각을 과거로 당김", EXTEND, this.now - H, this.park);
		this.s.check("겹침: 만료된 표시의 영역은 겹치지 않음", overlapOwner("game", this.lee, "docs/manual/guide.md"), null);
		this.s.pass("만료된 영역 안을 lee 표시에 추가", AREA, this.lee, "docs/manual/guide.md");
		this.s.pass("만료 정리(상태를 해제로)",
				"UPDATE work_claims SET status='released',released_at=?,released_by='system',release_reason='expired' "
						+ "WHERE status='active' AND expires_at<=?",
				this.now, this.now);
		this.s.check("만료 정리 뒤 park 상태",
				this.s.row("SELECT status,release_reason FROM work_claims WHERE id=?", this.park),
				List.of("released", "expired"));
	}

	private void 해제() {
		this.s.reject("이유 없는 해제 거절",
				"UPDATE work_claims SET status='released',released_at=?,released_by='kim' WHERE id=?", this.now,
				this.kim);
		this.s.reject("시각 없는 해제 거절", "UPDATE work_claims SET status='released' WHERE id=?", this.kim);
		this.s.reject("없는 해제 이유 거절",
				"UPDATE work_claims SET status='released',released_at=?,released_by='kim',release_reason='oops' WHERE id=?",
				this.now, this.kim);
		this.s.reject("작업 기록 연결은 done일 때만",
				"UPDATE work_claims SET status='released',released_at=?,released_by='kim',release_reason='manual',log_id=1 WHERE id=?",
				this.now, this.kim);
		this.s.reject("살아 있는 표시에 작업 기록만 붙이기 거절", "UPDATE work_claims SET log_id=1 WHERE id=?", this.kim);
		this.s.reject("소유자 변경 거절", "UPDATE work_claims SET author='lee' WHERE id=?", this.kim);
		this.s.reject("브랜치 변경 거절", "UPDATE work_claims SET branch='main' WHERE id=?", this.kim);
		this.s.reject("요약 고치기 거절(서버 계정에 권한 없음)", "UPDATE work_claims SET summary='로그인 API와 세션 작업' WHERE id=?", this.kim);
		this.s.pass("작업 기록과 함께 해제",
				"UPDATE work_claims SET status='released',released_at=?,released_by='kim',release_reason='done',log_id=1 WHERE id=?",
				this.now, this.kim);
		this.s.check("겹침: 해제된 표시의 영역은 겹치지 않음", overlapOwner("game", this.lee, "src/server/auth"), null);
		this.s.pass("해제된 영역을 lee 표시에 추가", AREA, this.lee, "src/server/auth");
		this.s.pass("해제 뒤 같은 브랜치로 새 표시 등록", CLAIM, "game", "kim", "backend", "feat/login", "로그인 2차", this.now,
				this.now + 4 * H);
	}

	private void 지우기와_고치기() {
		this.s.reject("표시 삭제 거절", "DELETE FROM work_claims WHERE id=?", this.kim);
		this.s.reject("영역 삭제 거절", "DELETE FROM work_claim_areas WHERE claim_id=?", this.lee);
		this.s.reject("영역 경로 고치기 거절",
				"UPDATE work_claim_areas SET path='src/other' WHERE claim_id=? AND path='src/client'", this.lee);
	}

	private void 묶음_등록() throws SQLException {
		this.s.inTransaction(() -> {
			this.s.execute(CLAIM, "game", "choi", "design", "feat/art", "그림 작업", this.now, this.now + 4 * H);
			long choi = cid("choi", "feat/art");
			this.s.execute(AREA, choi, "assets/art");
			this.s.execute(AREA, choi, "assets/art"); // 같은 표시에 같은 영역 두 번은 DB의 키가 막는다
		});
		this.s.check("묶음 등록 실패 시 표시가 남지 않음",
				this.s.number("SELECT count(*) FROM work_claims WHERE author='choi'"), 0L);
	}

	private void 경로_확인_조회() {
		this.s.check("경로 확인: 남이 잡은 폴더 안 파일", holder("src/server/auth/token.ts", "game"),
				List.of(List.of("lee", "src/server/auth")));
		this.s.check("경로 확인: 대소문자 달라도 찾음", holder("Src/Client/App.tsx", "game"),
				List.of(List.of("lee", "src/client")));
		this.s.check("경로 확인: 앞부분만 같은 폴더는 다른 영역", holder("src/server/auth2/x.ts", "game"),
				List.of(List.of("lee", "src/server/auth2")));
		this.s.check("경로 확인: 밑줄 든 해제 영역은 안 잡힘", holder("assets/ui_kit/button.png", "game"), List.of());
		this.s.check("경로 확인: 아무도 안 잡은 곳", holder("src/server/db/schema.ts", "game"), List.of());
		this.s.check("경로 확인: 해제된 파일 영역", holder("src/server/session.ts", "game"), List.of());
		this.s.check("경로 확인: 프로젝트가 다르면 따로", holder("src/server/auth/a.ts", "other"),
				List.of(List.of("lee", "src/server/auth")));
	}

	private void 만료된_표시를_둔_채_재등록() throws SQLException {
		this.s.pass("만료될 표시 하나 더 등록", CLAIM, "game", "yun", "qa", "feat/qa", "시험 작업", this.now - 5 * H,
				this.now + H);
		long yun = cid("yun", "feat/qa");
		this.s.pass("그 표시에 영역 추가", AREA, yun, "tests/e2e");
		this.s.pass("그 표시를 만료시킴", EXTEND, this.now - H, yun);
		this.s.pass("만료된 영역 일부를 다른 팀원이 먼저 등록", AREA, this.lee, "tests/e2e/login");
		this.s.execute(ClaimSql.SWEEP_EXPIRED, this.now, "game", this.now);
		this.s.pass("만료된 표시가 남아 있어도 같은 브랜치로 재등록", CLAIM, "game", "yun", "qa", "feat/qa", "시험 작업 2차", this.now,
				this.now + 4 * H);
		long yunAgain = cid("yun", "feat/qa");
		this.s.check("재등록할 때 만료된 표시가 해제로 정리됨",
				this.s.row("SELECT status,release_reason,released_by FROM work_claims WHERE id=?", yun),
				List.of("released", "expired", "system"));
		this.s.pass("재등록한 표시로 비어 있는 영역 등록", AREA, yunAgain, "tests/unit");
	}

	private void 알려_줄_것() {
		this.s.check("최근 끝난 작업: 같은 폴더", finished("src/server/auth"), List.of(List.of("kim", "feat/login")));
		this.s.check("최근 끝난 작업: 그 폴더 안 파일", finished("src/server/auth/token.ts"),
				List.of(List.of("kim", "feat/login")));
		this.s.check("최근 끝난 작업: 관계없는 폴더", finished("src/client"), List.of());
		this.s.check("내 표시가 만료됨: 만료된 주인이 물으면 알려 줌", this.s.row(MINE_EXPIRED, "game", "park", "docs/readme",
				this.now, "docs/manual/a.md", "docs/manual/a.md"), List.of("expired"));
		this.s.check("내 표시가 만료됨: 정상 해제한 사람에게는 안 알림", this.s.row(MINE_EXPIRED, "game", "kim", "feat/login", this.now,
				"src/server/auth/a.ts", "src/server/auth/a.ts"), null);
	}

	/** claim_area가 쓰는 겹침 조회로 except 표시를 빼고 겹치는 살아 있는 표시의 주인을 찾는다. 없으면 null이다. */
	private String overlapOwner(String project, long except, String path) {
		return this.claims.overlapping(project, except, path, this.now).map(ClaimDto::owner).orElse(null);
	}

	private long cid(String author, String branch) {
		return cid(author, branch, "game");
	}

	private long cid(String author, String branch, String project) {
		return this.s.number(
				"SELECT id FROM work_claims WHERE project=? AND author=? AND branch=? ORDER BY id DESC LIMIT 1",
				project, author, branch);
	}

	private List<List<Object>> holder(String path, String project) {
		return this.s.rows(HOLDER, project, this.now, path, path);
	}

	private List<List<Object>> finished(String path) {
		return this.s.rows(FINISHED, "game", this.now - 7 * 24 * H, path, path, path, path);
	}

}
