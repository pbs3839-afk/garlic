package garlic.project.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import garlic.TestDb;
import garlic.project.dto.KindDto;
import garlic.project.dto.RoleDto;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(properties = "garlic.tokens=")
class ProjectHistoryRulesTest {

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.useSplitAccounts(registry);
	}

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private ProjectRepository edits;

	private void newProject(String key, long now) {
		this.jdbc.update(ProjectSql.INSERT_PROJECT, key, key + " 프로젝트", now);
		this.jdbc.update(ProjectSql.COPY_ROLES, key, "lead", now, "_template");
		this.jdbc.update(ProjectSql.COPY_KINDS, key, "lead", now, "_template");
		this.jdbc.update(ProjectSql.ROLES_HISTORY, key);
		this.jdbc.update(ProjectSql.KINDS_HISTORY, key);
	}

	private List<Map<String, Object>> rows(String key, String target) {
		return this.jdbc.queryForList("SELECT `key`, changed_by, snapshot, changed_at FROM project_history "
				+ "WHERE project = ? AND target = ? ORDER BY id", key, target);
	}

	@Test
	void 웹훅_비밀값은_앱_계정으로_바꾸고_이력에는_켬과_끔만_남는다() {
		long now = System.currentTimeMillis();
		newProject("hook", now);
		String secret = "s".repeat(40);

		this.edits.setWebhookSecret("hook", secret, "lead", now + 1);
		assertThat(this.edits.webhookSecret("hook")).contains(secret);
		this.edits.setWebhookSecret("hook", null, "lead", now + 2);
		assertThat(this.edits.webhookSecret("hook")).isEmpty();

		List<String> snapshots = this.jdbc.queryForList("SELECT CAST(snapshot AS CHAR) FROM project_history "
				+ "WHERE project = 'hook' AND `key` = '#webhook' ORDER BY id", String.class);
		assertThat(snapshots).hasSize(2).noneMatch(s -> s.contains(secret));
		assertThatThrownBy(() -> this.edits.setWebhookSecret("hook", "짧다", "lead", now + 3))
			.isInstanceOf(DataAccessException.class);
	}

	@Test
	void 이름을_바꾸면_앞뒤_이름과_바꾼_사람이_기록에_남는다() {
		newProject("ren1", 1000);
		this.edits.rename("ren1", "새 이름", "boss", 2000);

		List<Map<String, Object>> rows = rows("ren1", "project");
		assertThat(rows).hasSize(1);
		assertThat(rows.get(0).get("key")).isEqualTo("ren1");
		assertThat(rows.get(0).get("changed_by")).isEqualTo("boss");
		assertThat(rows.get(0).get("changed_at")).isEqualTo(2000L);
		assertThat((String) rows.get(0).get("snapshot")).contains("\"label\": \"새 이름\"")
			.contains("\"before\": \"ren1 프로젝트\"");
	}

	@Test
	void 같은_이름으로_바꾸면_기록을_남기지_않는다() {
		newProject("ren2", 1000);
		this.edits.rename("ren2", "ren2 프로젝트", "boss", 2000);
		assertThat(rows("ren2", "project")).isEmpty();
		assertThat(this.jdbc.queryForObject("SELECT updated_at FROM projects WHERE `key` = 'ren2'", Long.class))
			.isZero();
	}

	@Test
	void 같은_때에_두_번_바꿔도_바꾼_때는_앞으로만_간다() {
		newProject("ren3", 1000);
		this.edits.rename("ren3", "첫 이름", "boss", 2000);
		this.edits.rename("ren3", "둘째 이름", "boss", 2000);
		assertThat(rows("ren3", "project")).extracting(row -> row.get("changed_at")).containsExactly(2000L, 2001L);
	}

	@Test
	void 역할과_종류를_넣거나_바꾸면_바뀐_뒤의_값이_기록에_남는다() {
		newProject("set1", 1000);
		this.edits.addRole("set1", new RoleDto("devops", "배포", false, true, false), "boss", 2000);
		this.edits.changeRole("set1", new RoleDto("devops", "배포와 운영", false, false, true), "boss", 3000);
		this.edits.changeKind("set1", new KindDto("contract", "파트 간 약속", false, false, true), "boss", 4000);

		assertThat(rows("set1", "role")).filteredOn(row -> "devops".equals(row.get("key")))
			.extracting(row -> (String) row.get("snapshot"))
			.satisfiesExactly(first -> assertThat(first).contains("\"label\": \"배포\"").contains("\"active\": 1")
						.contains("\"suggest_skills\": 0"),
					second -> assertThat(second).contains("\"label\": \"배포와 운영\"").contains("\"active\": 0")
						.contains("\"suggest_skills\": 1"));
		assertThat(rows("set1", "kind")).filteredOn(row -> "contract".equals(row.get("key")))
			.extracting(row -> (String) row.get("snapshot"))
			.satisfiesExactly(copied -> assertThat(copied).contains("\"needs_approval\": 1"),
					changed -> assertThat(changed).contains("\"needs_approval\": 0"));
	}

	@Test
	void 없는_역할을_바꾸면_기록을_남기지_않는다() {
		newProject("set2", 1000);
		int before = rows("set2", "role").size();
		this.edits.changeRole("set2", new RoleDto("ghost", "없음", false, true, false), "boss", 2000);
		assertThat(rows("set2", "role")).hasSize(before);
	}

	@Test
	void 서버_계정은_기록을_고치거나_지우지_못하고_대상은_역할_종류_프로젝트만_받는다() {
		newProject("ren4", 1000);
		assertThatThrownBy(() -> this.jdbc.update("INSERT INTO project_history(project, target, `key`, changed_by, snapshot, "
				+ "changed_at) VALUES ('ren4', 'item', 'x', 'boss', '{}', 1)"))
			.isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> this.jdbc.update("UPDATE project_history SET changed_by = 'x' WHERE project = 'ren4'"))
			.isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> this.jdbc.update("DELETE FROM project_history WHERE project = 'ren4'"))
			.isInstanceOf(DataAccessException.class);
	}

	@Test
	void 닫고_되살리면_기록이_남고_서버_계정은_프로젝트를_지우지_못한다() {
		newProject("close1", 1000);
		assertThat(this.edits.close("close1", "boss", 2000)).isTrue();
		assertThat(this.edits.close("close1", "boss", 2500)).isFalse();
		assertThat(this.edits.open("close1")).isFalse();
		assertThat(this.edits.reopen("close1", 1999, "boss", 3000)).isFalse();
		assertThat(this.edits.reopen("close1", 2000, "boss", 3000)).isTrue();
		assertThat(this.edits.open("close1")).isTrue();

		assertThat(rows("close1", "project")).extracting(row -> row.get("changed_at") + " " + row.get("snapshot"))
			.satisfiesExactly(closed -> assertThat(closed).startsWith("2000 ").contains("\"closed\": 1"),
					reopened -> assertThat(reopened).startsWith("3000 ").contains("\"closed\": 0"));
		assertThatThrownBy(() -> this.jdbc.update("UPDATE projects SET closed_at = 4000 WHERE `key` = 'close1'"))
			.isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> this.jdbc.update("DELETE FROM projects WHERE `key` = 'close1'"))
			.isInstanceOf(DataAccessException.class);
	}

	@Test
	void 이유_필요를_켜도_이유_없이_있던_항목은_폐기된다() {
		newProject("why1", 1000);
		this.jdbc.update("INSERT INTO items(project, title, kind, status, summary, reason, author, via, created_at, "
				+ "updated_at, updated_by, updated_via) VALUES ('why1', '속도 단위는 m/s', 'term', 'valid', '요약', NULL, "
				+ "'kim', 'agent', 2000, 2000, 'kim', 'agent')");
		long id = this.jdbc.queryForObject("SELECT id FROM items WHERE project = 'why1'", Long.class);
		this.jdbc.update("UPDATE kinds SET needs_reason = 1, updated_by = 'boss', updated_at = 3000 "
				+ "WHERE project = 'why1' AND `key` = 'term'");
		this.jdbc.update("UPDATE items SET status = 'retired', updated_at = 4000, updated_by = 'boss', updated_via = 'human' "
				+ "WHERE id = ?", id);
		assertThat(this.jdbc.queryForObject("SELECT status FROM items WHERE id = ?", String.class, id)).isEqualTo("retired");
	}

}
