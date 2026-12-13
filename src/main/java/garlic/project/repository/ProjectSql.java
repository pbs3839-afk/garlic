package garlic.project.repository;

import java.util.List;

public final class ProjectSql {

	public static final String INSERT_PROJECT = "INSERT INTO projects(`key`, label, created_at) VALUES (?, ?, ?)";

	public static final String COPY_ROLES = "INSERT INTO roles(project, `key`, label, active, for_all, updated_by, updated_at) "
			+ "SELECT ?, `key`, label, active, for_all, ?, ? FROM roles WHERE project = ?";

	public static final String COPY_KINDS = "INSERT INTO kinds(project, `key`, label, needs_approval, needs_reason, is_setting, active, updated_by, updated_at) "
			+ "SELECT ?, `key`, label, needs_approval, needs_reason, is_setting, active, ?, ? FROM kinds WHERE project = ?";

	public static final String ROLES_HISTORY = "INSERT INTO project_history(project, target, `key`, changed_by, snapshot, changed_at) "
			+ "SELECT project, 'role', `key`, updated_by, JSON_OBJECT('label', label, 'active', active, 'for_all', for_all, 'suggest_skills', suggest_skills), updated_at "
			+ "FROM roles WHERE project = ?";

	public static final String KINDS_HISTORY = "INSERT INTO project_history(project, target, `key`, changed_by, snapshot, changed_at) "
			+ "SELECT project, 'kind', `key`, updated_by, JSON_OBJECT('label', label, 'needs_approval', needs_approval, "
			+ "'needs_reason', needs_reason, 'is_setting', is_setting, 'active', active), updated_at "
			+ "FROM kinds WHERE project = ?";

	public static final String ROLE_HISTORY = ROLES_HISTORY + " AND `key` = ?";

	public static final String KIND_HISTORY = KINDS_HISTORY + " AND `key` = ?";

	public static final String LABEL_HISTORY = "INSERT INTO project_history(project, target, `key`, changed_by, snapshot, changed_at) "
			+ "VALUES (?, 'project', ?, ?, JSON_OBJECT('label', ?, 'before', ?), ?)";

	public static final String PATHS_HISTORY = "INSERT INTO project_history(project, target, `key`, changed_by, snapshot, changed_at) "
			+ "VALUES (?, 'project', '#paths', ?, JSON_OBJECT('repos', ?, 'part_paths', ?), ?)";

	public static final String WEBHOOK_HISTORY = "INSERT INTO project_history(project, target, `key`, changed_by, snapshot, changed_at) "
			+ "VALUES (?, 'project', '#webhook', ?, JSON_OBJECT('on', ?), ?)";

	public static final String CLOSED_HISTORY = "INSERT INTO project_history(project, target, `key`, changed_by, snapshot, changed_at) "
			+ "VALUES (?, 'project', ?, ?, JSON_OBJECT('label', ?, 'closed', ?), ?)";

	public static final List<String> ALL = List.of(INSERT_PROJECT, COPY_ROLES, COPY_KINDS, ROLES_HISTORY, KINDS_HISTORY);

	private ProjectSql() {
	}

}
