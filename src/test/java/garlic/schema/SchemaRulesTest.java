package garlic.schema;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import javax.sql.DataSource;

import garlic.TestDb;
import garlic.schema.SqlScript.Stmt;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * migrations/0001_init.sql, 0003_roles_for_all.sql, 0004_setting_kind.sql 의 규칙 109건. 앞의 97건은 SQLite 때의
 * test_schema.py 와 순서와 이름이 같다. 0003의 6건과 0004의 6건은 "프로젝트마다 세팅이 따로다"에 넣었다.
 *
 * <p>서버가 쓰는 DataSource와 Flyway로 만든 MySQL 데이터베이스에 보낸다.
 */
@SpringBootTest(properties = "garlic.tokens=")
class SchemaRulesTest {

	private static final String INSERT_ITEM = "INSERT INTO items(project,title,kind,status,summary,reason,author,via,"
			+ "approved_by,approved_at,created_at,updated_at,updated_by,updated_via,replaces) "
			+ "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";

	private static final String INSERT_LOG = "INSERT INTO work_logs(project,author,agent_role,summary,changed,"
			+ "next_role,handoff_note,branch,pr,created_at) VALUES (?,?,?,?,?,?,?,?,?,?)";

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.useSplitAccounts(registry);
	}

	@Autowired
	private DataSource dataSource;

	private final JsonMapper json = JsonMapper.builder().build();

	private SqlScript s;

	private long t = System.currentTimeMillis();

	private long term;

	private long design;

	private long decision;

	private long contract;

	@TestFactory
	List<DynamicTest> 테이블_규칙() throws SQLException {
		try (SqlScript script = new SqlScript(this.dataSource)) {
			this.s = script;
			this.s.newProject("game", "게임 프로젝트", "_template", "lead", this::tick);
			넣기();
			역할();
			승인();
			폐기();
			고치기();
			변경_이력();
			작업_기록();
			프로젝트마다_세팅이_따로다();
			대체_제안();
			조회();
			return this.s.tests(78);
		}
	}

	private void 넣기() {
		this.s.pass("용어를 에이전트가 넣으면 바로 유효", add("속도 단위는 m/s", "term", "valid", "kim", "agent"));
		this.s.pass("게임 기획을 에이전트가 넣으면 바로 유효", add("점프는 2단까지 된다", "game_design", "valid", "kim", "agent"));
		this.s.pass("결정을 검토 필요로 넣기",
				add("서버는 Workers에 둔다", "decision", "review", "kim", "agent").reason("무료 한도 안에서 된다"));
		// 이유가 필요한 종류, 승인이 필요한 종류를 에이전트가 바로 유효로 넣기, 빈 제목, 만든 사람이 처음 바꾼 사람:
		// 서버 코드가 거르고 맞춘다(AddItemTool, ItemRules, ItemToolsTest, 결정 #29).
		this.s.pass("파트 간 약속을 검토 필요로 넣기", add("목록은 20건씩", "contract", "review", "kim", "agent"));
		this.s.pass("사람이 승인자와 함께 결정을 바로 유효로 넣기",
				add("브랜치는 기능별로", "decision", "valid", "lee", "human").reason("충돌을 줄인다").approvedBy("lee"));
		this.s.reject("없는 종류 거절", add("t", "nope", "valid", "kim", "agent"));
		this.s.reject("없는 프로젝트 거절", add("t", "term", "valid", "kim", "agent").project("zzz"));
		this.s.reject("없는 상태 거절", add("t", "term", "done", "kim", "agent"));
		this.s.reject("제목 121자 거절", add("가".repeat(121), "term", "valid", "kim", "agent"));
		this.s.reject("요약 301자 거절", add("t", "term", "valid", "kim", "agent").summary("가".repeat(301)));
		this.s.reject("제목이 같은 유효 항목 거절", add("속도 단위는 m/s", "term", "valid", "lee", "agent"));
		this.s.pass("제목이 같아도 검토 필요면 허용", add("속도 단위는 m/s", "contract", "review", "lee", "agent"));

		this.term = iid("속도 단위는 m/s", "valid");
		this.design = iid("점프는 2단까지 된다");
		this.decision = iid("서버는 Workers에 둔다");
		this.contract = iid("목록은 20건씩");
	}

	private void 역할() {
		this.s.pass("역할 연결", "INSERT INTO item_roles VALUES (?,'game','frontend')", this.design);
		this.s.reject("없는 역할 거절", "INSERT INTO item_roles VALUES (?,'game','ghost')", this.design);
		this.s.reject("같은 역할 두 번 거절", "INSERT INTO item_roles VALUES (?,'game','frontend')", this.design);
	}

	/**
	 * 승인과 반려. 사람만 승인하고 승인자를 적는 것, 확정 항목을 검토로 되돌리지 않는 것, 이유를 지우지 않는 것은 서버 코드가
	 * 지킨다(Reviews, AdminItemApi, 결정 #29).
	 */
	private void 승인() {
		this.s.pass("사람이 승인",
				upd("status='valid', approved_by='lee', approved_at=?", this.decision, "lee", "human", this.t));
		this.s.pass("사람이 약속 반려", upd("status='retired'", this.contract, "lee", "human"));
	}

	/**
	 * 폐기. 에이전트는 자기 주인이 만든 항목만 폐기하고, 자기 자신으로 대체하지 않고, 폐기한 항목은 되살리지 않는다: 서버 코드가
	 * 거른다(RetireItemTool, Items, 결정 #29).
	 */
	private void 폐기() {
		this.s.pass("에이전트가 자기 주인의 항목 폐기와 대체 연결",
				upd("status='retired', replaced_by=?", this.term, "kim", "agent", this.design));
		this.s.pass("폐기된 뒤에는 같은 제목의 유효 항목 허용", add("속도 단위는 m/s", "term", "valid", "lee", "agent"));
	}

	/**
	 * 고치기. 에이전트가 내용을 고치지 않는 것과 고칠 때마다 시각을 올리는 것은 서버 코드가 지킨다(결정 #29). 만든 사람과 종류는
	 * 서버 계정에 UPDATE 권한이 없고, 지우기는 DELETE 권한이 없어서 막힌다(R_app_grants.sql).
	 */
	private void 고치기() {
		this.s.pass("사람이 제목 고치기", upd("title='점프는 2단까지만 된다'", this.design, "lee", "human"));
		this.s.reject("만든 사람 바꾸기 거절", upd("author='lee'", this.design, "lee", "human"));
		this.s.reject("종류 바꾸기 거절", upd("kind='term'", this.decision, "lee", "human"));
		this.s.reject("항목 삭제 거절", "DELETE FROM items WHERE id=?", this.term);
	}

	/**
	 * 변경 이력은 서버 코드가 쓴다(Items.history, 결정 #29). 무엇이 남는지는 AdminApiTest, ItemApiTest, ItemToolsTest가 본다. 여기서는 서버 계정이 이력을
	 * 넣기만 하고 고치거나 지우지 못하는 것을 본다.
	 */
	private void 변경_이력() {
		this.s.pass("이력 한 줄 넣기", "INSERT INTO item_history(item_id, `change`, changed_by, via, snapshot, changed_at) "
				+ "VALUES (?, 'create', 'kim', 'agent', '{}', ?)", this.term, tick());
		this.s.reject("없는 변경 종류 거절", "INSERT INTO item_history(item_id, `change`, changed_by, via, snapshot, changed_at) "
				+ "VALUES (?, 'delete', 'kim', 'agent', '{}', ?)", this.term, tick());
		this.s.reject("이력 수정 거절", "UPDATE item_history SET changed_by='x' WHERE item_id=?", this.term);
		this.s.reject("이력 삭제 거절", "DELETE FROM item_history WHERE item_id=?", this.term);
	}

	private void 작업_기록() {
		this.s.pass("작업 기록", INSERT_LOG, "game", "kim", "backend", "로그인 추가", "토큰 검사 넣음", null, null, "feat/login",
				null, tick());
		this.s.pass("인수인계 기록", INSERT_LOG, "game", "kim", "backend", "API 완성", "응답 형식 확정", "frontend",
				"목록은 20건씩 온다", "feat/api", "#12", tick());
		this.s.reject("넘길 말 없는 인수인계 거절", INSERT_LOG, "game", "kim", "backend", "s", "c", "frontend", null, null, null,
				tick());
		this.s.reject("빈 넘길 말 거절", INSERT_LOG, "game", "kim", "backend", "s", "c", "frontend", "", null, null,
				tick());
		this.s.pass("근거 지식 연결", "INSERT INTO work_log_items(log_id,item_id,project) VALUES (1,?,'game')", this.decision);
		this.s.reject("작업 기록 고치기 거절", "UPDATE work_logs SET changed='다른 내용' WHERE id=1");
		this.s.reject("작업 기록 삭제 거절", "DELETE FROM work_logs WHERE id=1");
		this.s.reject("근거 연결 삭제 거절", "DELETE FROM work_log_items WHERE log_id=1");
	}

	private void 프로젝트마다_세팅이_따로다() throws SQLException {
		this.s.newProject("web", "웹 프로젝트", "game", "lead", this::tick);
		this.s.check("새 프로젝트가 역할과 종류를 복사해 옴",
				List.of(this.s.number("SELECT count(*) FROM roles WHERE project='web'"),
						this.s.number("SELECT count(*) FROM kinds WHERE project='web'")),
				List.of(7L, 6L));
		this.s.pass("프로젝트에 역할 추가",
				"INSERT INTO roles(project,`key`,label,updated_by,updated_at) VALUES ('web','devops','배포','lead',?)",
				tick());
		this.s.pass("이 프로젝트만 약속을 승인 없이 받게 바꾸기",
				"UPDATE kinds SET needs_approval=0, updated_by='lead', updated_at=? WHERE project='web' AND `key`='contract'",
				tick());
		this.s.pass("바꾼 프로젝트에서는 에이전트의 약속이 바로 유효",
				add("API는 /v1로 시작한다", "contract", "valid", "kim", "agent").project("web"));
		// 다른 프로젝트는 그대로 승인이 필요하다는 것은 서버 코드가 종류의 설정을 보고 정한다(AddItemTool, 결정 #29).
		this.s.pass("제목이 같아도 프로젝트가 다르면 허용",
				add("점프는 2단까지만 된다", "term", "valid", "kim", "agent").project("web"));
		long webItem = iid("API는 /v1로 시작한다");
		this.s.reject("다른 프로젝트에만 있는 역할 연결 거절", "INSERT INTO item_roles VALUES (?,'game','devops')", this.design);
		this.s.reject("항목과 프로젝트가 다른 역할 연결 거절", "INSERT INTO item_roles VALUES (?,'web','frontend')", this.design);
		this.s.reject("다른 프로젝트 항목으로 대체 거절",
				upd("status='retired', replaced_by=?", this.design, "lee", "human", webItem));
		this.s.reject("다른 프로젝트 항목을 근거로 연결 거절", "INSERT INTO work_log_items(log_id,item_id,project) VALUES (2,?,'game')", webItem);
		this.s.reject("다른 프로젝트에만 있는 역할로 작업 기록 거절", INSERT_LOG, "game", "kim", "devops", "s", "c", null, null,
				null, null, tick());
		this.s.reject("역할 삭제 거절", "DELETE FROM roles WHERE project='web' AND `key`='qa'");
		this.s.pass("안 쓰는 역할은 꺼 둔다",
				"UPDATE roles SET active=0, updated_by='lead', updated_at=? WHERE project='web' AND `key`='qa'", tick());
		// 0003_roles_for_all.sql: 모든 역할에게 보이는 역할.
		this.s.check("기본 틀에서는 공통 역할만 모두에게 보임",
				this.s.column("SELECT `key` FROM roles WHERE project='_template' AND for_all=1"), List.of("common"));
		this.s.check("새 프로젝트가 모두에게 보이는 역할도 복사해 옴",
				this.s.column("SELECT `key` FROM roles WHERE project='web' AND for_all=1"), List.of("common"));
		this.s.reject("모두에게 보임 값은 0과 1만",
				"UPDATE roles SET for_all=2, updated_by='lead', updated_at=? WHERE project='web' AND `key`='common'",
				tick());
		this.s.pass("이 프로젝트만 공통 역할을 모두에게 보이지 않게 바꾸기",
				"UPDATE roles SET for_all=0, updated_by='lead', updated_at=? WHERE project='web' AND `key`='common'",
				tick());
		this.s.check("다른 프로젝트의 공통 역할은 그대로",
				this.s.number("SELECT for_all FROM roles WHERE project='game' AND `key`='common'"), 1L);
		List<Long> shown = new ArrayList<>();
		for (Object snapshot : this.s.column("SELECT snapshot FROM project_history "
				+ "WHERE project='web' AND target='role' AND `key`='common' ORDER BY id")) {
			shown.add(this.json.readTree((String) snapshot).get("for_all").asLong());
		}
		// 프로젝트를 만들 때 복사한 값만 이력에 있다. 그 뒤에 바꾼 것은 서버 코드(ProjectEdits)가 적는다.
		this.s.check("세팅 변경 이력: 만들 때 복사한 기록", shown, List.of(1L));
		// 0004_setting_kind.sql: AI 세팅을 담는 종류.
		this.s.check("기본 틀에서는 AI 세팅 종류 하나만 세팅을 담음",
				this.s.column("SELECT `key` FROM kinds WHERE project='_template' AND is_setting=1"), List.of("setting"));
		this.s.check("새 프로젝트가 AI 세팅 종류도 복사해 오고 승인이 필요함",
				this.s.rows("SELECT `key`, needs_approval FROM kinds WHERE project='web' AND is_setting=1"),
				List.of(List.of("setting", 1L)));
		this.s.reject("AI 세팅 값은 0과 1만",
				"UPDATE kinds SET is_setting=2, updated_by='lead', updated_at=? WHERE project='web' AND `key`='term'",
				tick());
		this.s.pass("이 프로젝트만 용어를 AI 세팅으로 바꾸기",
				"UPDATE kinds SET is_setting=1, updated_by='lead', updated_at=? WHERE project='web' AND `key`='term'",
				tick());
		this.s.check("다른 프로젝트의 용어는 그대로",
				this.s.number("SELECT is_setting FROM kinds WHERE project='game' AND `key`='term'"), 0L);
		List<Long> settings = new ArrayList<>();
		for (Object snapshot : this.s.column("SELECT snapshot FROM project_history "
				+ "WHERE project='web' AND target='kind' AND `key`='term' ORDER BY id")) {
			settings.add(this.json.readTree((String) snapshot).get("is_setting").asLong());
		}
		this.s.check("세팅 변경 이력: 만들 때 복사한 AI 세팅 값", settings, List.of(0L));
		this.s.reject("종류 삭제 거절", "DELETE FROM kinds WHERE project='web' AND `key`='term'");
		this.s.reject("프로젝트 삭제 거절", "DELETE FROM projects WHERE `key`='web'");

		List<List<Object>> changes = new ArrayList<>();
		for (List<Object> row : this.s.rows("SELECT changed_by, snapshot FROM project_history "
				+ "WHERE project='web' AND target='kind' AND `key`='contract' ORDER BY id")) {
			changes.add(List.of(row.get(0), this.json.readTree((String) row.get(1)).get("needs_approval").asLong()));
		}
		this.s.check("세팅 변경 이력: 만들 때 복사한 약속의 승인 값", changes, List.of(List.of("lead", 1L)));
		this.s.reject("세팅 변경 이력 수정 거절", "UPDATE project_history SET changed_by='x' WHERE id=1");
		this.s.reject("세팅 변경 이력 삭제 거절", "DELETE FROM project_history WHERE id=1");
	}

	/** 같은 항목을 바꾸자는 제안이 둘이어도 하나만 유효가 된다. */
	private void 대체_제안() {
		this.s.pass("사람이 약속을 유효로 넣기", add("쿠폰은 주문당 한 장", "contract", "valid", "lee", "human").approvedBy("lee"));
		long old = iid("쿠폰은 주문당 한 장");
		this.s.pass("대체 제안 1 올리기", add("쿠폰은 주문당 두 장까지", "contract", "review", "kim", "agent").replaces(old));
		this.s.pass("대체 제안 2 올리기", add("쿠폰은 금액 제한만 둔다", "contract", "review", "park", "agent").replaces(old));
		long first = iid("쿠폰은 주문당 두 장까지");
		long second = iid("쿠폰은 금액 제한만 둔다");
		// 옛 항목을 먼저 폐기하고 이 제안에 이어야 승인하는 것, 대체 연결은 한 번만: 서버 코드가 지킨다(Reviews, 결정 #29).
		this.s.pass("옛 항목을 폐기하고 제안 1에 연결", upd("status='retired', replaced_by=?", old, "lee", "human", first));
		this.s.pass("제안 1 승인",
				upd("status='valid', approved_by='lee', approved_at=?", first, "lee", "human", this.t));
		this.s.reject("같은 항목을 대신하는 제안 2 승인 거절",
				upd("status='valid', approved_by='lee', approved_at=?", second, "lee", "human", this.t));
		this.s.check("대체 뒤 유효한 것은 제안 1뿐",
				this.s.rows("SELECT title FROM items WHERE status='valid' AND (id=? OR replaces=?)", old, old),
				List.of(List.of("쿠폰은 주문당 두 장까지")));
		// 이미 폐기된 항목을 대신하는 새 제안은 서버 코드가 거른다(AddItemTool.checkReplaceable, 결정 #29).
		this.s.reject("제안의 대체 대상 바꾸기 거절", upd("replaces=?", second, "lee", "human", first));
		this.s.pass("남은 제안 2 반려", upd("status='retired'", second, "lee", "human"));
		this.s.pass("용어 넣기", add("체력은 HP로 적는다", "term", "valid", "kim", "agent"));
		long hp = iid("체력은 HP로 적는다");
		this.s.pass("용어를 대신하는 새 용어 넣기", add("체력은 hp로 적는다", "term", "valid", "kim", "agent").replaces(hp));
		this.s.reject("같은 용어를 대신하는 유효 항목 하나 더 거절",
				add("체력은 health로 적는다", "term", "valid", "kim", "agent").replaces(hp));
	}

	private void 조회() {
		this.s.check("역할로 거른 유효 항목",
				this.s.rows("SELECT i.title FROM items i JOIN item_roles r ON r.item_id=i.id "
						+ "WHERE i.project='game' AND i.status='valid' AND r.role IN ('common','frontend')"),
				List.of(List.of("점프는 2단까지만 된다")));
		this.s.check("프론트가 넘겨받은 작업",
				this.s.rows("SELECT summary,handoff_note FROM work_logs WHERE project='game' AND next_role='frontend'"),
				List.of(List.of("API 완성", "목록은 20건씩 온다")));
	}

	private long tick() {
		return ++this.t;
	}

	private Add add(String title, String kind, String status, String author, String via) {
		return new Add(title, kind, status, author, via);
	}

	/** 항목을 바꾼다. 바꿀 때마다 시각과 바꾼 사람을 같이 적는다. */
	private Stmt upd(String set, long item, String by, String via, Object... args) {
		long now = tick();
		List<Object> all = new ArrayList<>(List.of(args));
		all.addAll(List.of(now, by, via, item));
		return new Stmt("UPDATE items SET " + set + ", updated_at=?, updated_by=?, updated_via=? WHERE id=?",
				all.toArray());
	}

	private long iid(String title) {
		return this.s.number("SELECT id FROM items WHERE title=? ORDER BY id DESC LIMIT 1", title);
	}

	private long iid(String title, String status) {
		return this.s.number("SELECT id FROM items WHERE title=? AND status=? ORDER BY id DESC LIMIT 1", title, status);
	}

	/** 새 항목 한 줄. 시각은 보낼 때 정한다. */
	private final class Add implements Supplier<Stmt> {

		private final String title;

		private final String kind;

		private final String status;

		private final String author;

		private final String via;

		private String project = "game";

		private String summary = "요약";

		private String reason;

		private String approvedBy;

		private String updatedBy;

		private Long replaces;

		private Add(String title, String kind, String status, String author, String via) {
			this.title = title;
			this.kind = kind;
			this.status = status;
			this.author = author;
			this.via = via;
		}

		Add project(String project) {
			this.project = project;
			return this;
		}

		Add summary(String summary) {
			this.summary = summary;
			return this;
		}

		Add reason(String reason) {
			this.reason = reason;
			return this;
		}

		Add approvedBy(String approvedBy) {
			this.approvedBy = approvedBy;
			return this;
		}

		Add updatedBy(String updatedBy) {
			this.updatedBy = updatedBy;
			return this;
		}

		Add replaces(long replaces) {
			this.replaces = replaces;
			return this;
		}

		@Override
		public Stmt get() {
			long now = tick();
			return new Stmt(INSERT_ITEM, this.project, this.title, this.kind, this.status, this.summary, this.reason,
					this.author, this.via, this.approvedBy, (this.approvedBy != null) ? now : null, now, now,
					(this.updatedBy != null) ? this.updatedBy : this.author, this.via, this.replaces);
		}

	}

}
