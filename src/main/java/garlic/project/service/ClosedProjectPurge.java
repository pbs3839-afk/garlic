package garlic.project.service;

import java.io.PrintStream;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import garlic.common.Rejection;
import garlic.common.Times;

/** 닫은 지 30일이 지난 프로젝트를 보여 주고, 확인한 하나를 딸린 줄까지 지운다. owner 명령의 --purge-closed가 쓴다. */
final class ClosedProjectPurge {

	/** 지울 표와 그 프로젝트의 줄을 고르는 조건. 외래 키가 막지 않게 가리키는 쪽이 먼저다. projects는 맨 끝이다. */
	static final Map<String, String> TABLES = tables();

	private record Closed(String key, String label, long closedAt) {
	}

	private ClosedProjectPurge() {
	}

	private static Map<String, String> tables() {
		String own = "project = ?";
		Map<String, String> tables = new LinkedHashMap<>();
		tables.put("setting_recommendations", own);
		tables.put("skill_searches", own);
		tables.put("setting_picks", own);
		tables.put("setting_options", own);
		tables.put("setting_groups", own);
		tables.put("setting_watches", own);
		tables.put("work_claim_areas", "claim_id IN (SELECT id FROM work_claims WHERE project = ?)");
		tables.put("work_claims", own);
		tables.put("work_log_items", own);
		tables.put("work_logs", own);
		tables.put("task_history", "task_id IN (SELECT id FROM tasks WHERE project = ?)");
		tables.put("tasks", own);
		tables.put("item_history", "item_id IN (SELECT id FROM items WHERE project = ?)");
		tables.put("item_roles", own);
		tables.put("items", own);
		tables.put("agent_logins", own);
		tables.put("members", own);
		tables.put("invites", own);
		tables.put("project_people", own);
		tables.put("project_history", own);
		tables.put("kinds", own);
		tables.put("roles", own);
		tables.put("projects", "`key` = ?");
		return tables;
	}

	/** 지울 수 있는 프로젝트를 보여 준다. 아무것도 지우지 않는다. project가 null이면 모두 본다. */
	static void show(Connection connection, String project, long now, PrintStream out) throws SQLException {
		List<Closed> due = (project == null) ? due(connection, now) : List.of(requireDue(connection, project, now));
		if (due.isEmpty()) {
			out.println("닫은 지 " + ProjectCloseService.REOPEN_WITHIN.toDays() + "일이 지난 프로젝트가 없다.");
			return;
		}
		for (Closed closed : due) {
			out.println(closed.key() + "(" + closed.label() + "): " + Times.at(closed.closedAt()) + "에 닫음, "
					+ Times.ago(now, closed.closedAt()));
			for (Map.Entry<String, String> table : TABLES.entrySet()) {
				long rows = count(connection, table.getKey(), table.getValue(), closed.key());
				if (rows > 0) {
					out.println("  " + table.getKey() + " " + rows + "줄");
				}
			}
		}
		out.println();
		out.println("아무것도 지우지 않았다. 지우면 되돌릴 수 없다. 하나씩 이렇게 지운다:");
		for (Closed closed : due) {
			out.println("  owner --purge-closed --project " + closed.key() + " --confirm " + closed.key());
		}
	}

	/** 프로젝트 하나를 딸린 줄까지 지운다. 닫은 지 30일이 지나지 않았으면 거절한다. 부르는 쪽이 트랜잭션을 연다. */
	static void purge(Connection connection, String project, long now, PrintStream out) throws SQLException {
		// 되살리기도 이 줄을 잠근다. 잠근 뒤에 본 닫은 때로 정해야 그 사이에 되살린 프로젝트를 지우지 않는다
		Closed closed = requireDue(connection, project, now);
		// 항목끼리 서로 가리켜서(대신한 항목, 대신된 항목) 그대로는 지워지지 않는다
		update(connection, "UPDATE items SET replaces = NULL, replaced_by = NULL WHERE project = ?", project);
		long rows = 0;
		for (Map.Entry<String, String> table : TABLES.entrySet()) {
			rows += update(connection, "DELETE FROM " + table.getKey() + " WHERE " + table.getValue(), project);
		}
		out.println("프로젝트 " + closed.key() + "(" + closed.label() + ")와 딸린 것을 모두 지웠다(" + rows
				+ "줄). 백업 파일에는 14일까지 남는다.");
	}

	private static List<Closed> due(Connection connection, long now) throws SQLException {
		try (PreparedStatement statement = connection.prepareStatement(
				"SELECT `key`, label, closed_at FROM projects WHERE closed_at < ? ORDER BY closed_at, `key`")) {
			statement.setLong(1, now - ProjectCloseService.REOPEN_WITHIN.toMillis());
			List<Closed> due = new ArrayList<>();
			try (ResultSet rs = statement.executeQuery()) {
				while (rs.next()) {
					due.add(new Closed(rs.getString(1), rs.getString(2), rs.getLong(3)));
				}
			}
			return due;
		}
	}

	private static Closed requireDue(Connection connection, String project, long now) throws SQLException {
		try (PreparedStatement statement = connection
			.prepareStatement("SELECT `key`, label, closed_at FROM projects WHERE `key` = ? FOR UPDATE")) {
			statement.setString(1, project);
			try (ResultSet rs = statement.executeQuery()) {
				if (!rs.next()) {
					throw new Rejection("프로젝트 '" + project + "'가 없다.", "");
				}
				Closed closed = new Closed(rs.getString(1), rs.getString(2), rs.getLong(3));
				if (rs.wasNull()) {
					throw new Rejection("프로젝트 '" + project + "'는 닫히지 않았다. 닫은 프로젝트만 지운다.", "");
				}
				if (now - closed.closedAt() <= ProjectCloseService.REOPEN_WITHIN.toMillis()) {
					throw new Rejection("프로젝트 '" + project + "'는 닫은 지 " + ProjectCloseService.REOPEN_WITHIN.toDays()
							+ "일이 지나지 않았다(" + Times.at(closed.closedAt()) + "에 닫음). 주인이 되살릴 수 있어서 지우지 않는다.", "");
				}
				return closed;
			}
		}
	}

	private static long count(Connection connection, String table, String where, String project) throws SQLException {
		try (PreparedStatement statement = connection
			.prepareStatement("SELECT count(*) FROM " + table + " WHERE " + where)) {
			statement.setString(1, project);
			try (ResultSet rs = statement.executeQuery()) {
				rs.next();
				return rs.getLong(1);
			}
		}
	}

	private static int update(Connection connection, String sql, String project) throws SQLException {
		try (PreparedStatement statement = connection.prepareStatement(sql)) {
			statement.setString(1, project);
			return statement.executeUpdate();
		}
	}

}
