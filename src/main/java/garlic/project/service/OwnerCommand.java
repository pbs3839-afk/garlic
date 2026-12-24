package garlic.project.service;

import java.io.PrintStream;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

import garlic.auth.Tokens;
import garlic.common.Rejection;
import garlic.member.service.MemberRules;
import garlic.project.repository.ProjectSql;

/** 서버에서 돌리는 owner 명령. 프로젝트가 없으면 만들고, 주인 자리 초대 링크를 만든다. 닫은 지 30일이 지난 프로젝트도 지운다. */
public final class OwnerCommand {

	public static final String NAME = "owner";

	private static final String BY = "server";

	private static final long INVITE_LIFE = 7L * 24 * 3600 * 1000;

	private static final String PURGE = "purge-closed";

	private static final String USAGE = """
			쓰는 법: java -jar garlic.jar owner --project 프로젝트키 --email 주인의구글메일 [--name 옛토큰이름] [--label "프로젝트 이름"] [--from 복사할프로젝트]
			  --project  프로젝트 키. 영어 소문자, 숫자, -, _ 로 40자까지.
			  --email    그 메일에 주인 자리 초대 링크를 만든다. 그 사람이 구글로 로그인해 수락하면 주인이 된다.
			  --name     그 이름의 옛 토큰과 기록을 수락한 사람에게 잇고, 그 이름으로 들어오게 한다.
			  --label    프로젝트를 새로 만들 때의 이름. 프로젝트가 이미 있으면 쓰지 않는다.
			  --from     역할과 종류를 복사해 올 프로젝트. 적지 않으면 기본 틀(_template)이다.
			닫은 지 30일이 지난 프로젝트 지우기: java -jar garlic.jar owner --purge-closed [--project 프로젝트키 [--confirm 프로젝트키]]
			  --confirm이 없으면 무엇이 지워지는지 보여 주기만 한다. 적으면 그 프로젝트를 딸린 것까지 지운다. 되돌릴 수 없다.
			DB는 서버와 같은 환경 변수로 찾는다: GARLIC_DB_URL, GARLIC_DB_USER, GARLIC_DB_PASSWORD.
			--purge-closed는 GARLIC_DB_MIGRATION_USER, GARLIC_DB_MIGRATION_PASSWORD가 있으면 그 계정을 쓴다.""";

	static Supplier<String> publicUrl = () -> System.getenv("GARLIC_PUBLIC_URL");

	private OwnerCommand() {
	}

	/**
	 * 환경 변수의 DB에 접속해 명령을 돌린다.
	 *
	 * @return 끝낸 코드. 0은 성공, 1은 DB 오류, 2는 입력이 틀렸거나 거절됨
	 */
	public static int run(String[] args, Map<String, String> env, PrintStream out, PrintStream err) {
		String url = env.getOrDefault("GARLIC_DB_URL", "jdbc:mysql://localhost:3306/garlic");
		String user = env.getOrDefault("GARLIC_DB_USER", "garlic");
		String password = env.getOrDefault("GARLIC_DB_PASSWORD", "");
		// 서버 계정에는 DELETE가 없다. 지울 때만 변경 파일을 적용하는 계정으로 붙는다
		if (List.of(args).contains("--" + PURGE)) {
			user = env.getOrDefault("GARLIC_DB_MIGRATION_USER", user);
			password = env.getOrDefault("GARLIC_DB_MIGRATION_PASSWORD", password);
		}
		try (Connection connection = DriverManager.getConnection(url, user, password)) {
			return run(args, connection, Clock.systemUTC(), out, err);
		}
		catch (SQLException e) {
			err.println("DB에 접속하지 못했다(" + e.getSQLState() + "). GARLIC_DB_URL, GARLIC_DB_USER, GARLIC_DB_PASSWORD를 확인한다.");
			return 1;
		}
	}

	/** 받은 접속으로 명령을 돌린다. 한 트랜잭션으로 하고, 거절되거나 실패하면 모두 되돌린다. 끝낸 코드는 위와 같다. */
	public static int run(String[] args, Connection connection, Clock clock, PrintStream out, PrintStream err) {
		Map<String, String> options;
		try {
			options = parse(args);
			if (options.containsKey("project")) {
				MemberRules.checkProjectKey(options.get("project"), "--project");
			}
			if (options.containsKey("name")) {
				options.put("name", MemberRules.normalize(options.get("name")));
				MemberRules.checkName(options.get("name"), "--name");
			}
			if (options.containsKey("email")) {
				String email = options.get("email").trim().toLowerCase(Locale.ROOT);
				if (email.length() > 320 || !email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
					throw new Rejection("메일 모양이 틀렸다.", "");
				}
				options.put("email", email);
			}
		}
		catch (Rejection rejection) {
			err.println(rejection.reason());
			err.println(USAGE);
			return 2;
		}
		try {
			boolean auto = connection.getAutoCommit();
			connection.setAutoCommit(false);
			boolean committed = false;
			try {
				if (!options.containsKey(PURGE)) {
					ownerInvite(connection, options, clock.millis(), base(), out);
				}
				else if (options.containsKey("confirm")) {
					ClosedProjectPurge.purge(connection, options.get("project"), clock.millis(), out);
				}
				else {
					ClosedProjectPurge.show(connection, options.get("project"), clock.millis(), out);
				}
				connection.commit();
				committed = true;
				return 0;
			}
			catch (Rejection rejection) {
				err.println(rejection.reason());
				err.println("아무것도 바꾸지 않았다.");
				return 2;
			}
			finally {
				if (!committed) {
					connection.rollback();
				}
				connection.setAutoCommit(auto);
			}
		}
		catch (SQLException e) {
			err.println("DB가 거절했다(" + e.getMessage() + "). 아무것도 바꾸지 않았다. 서버를 한 번 띄워 테이블을 만든 뒤에 이 명령을 돌린다.");
			return 1;
		}
	}

	private static String base() {
		String url = publicUrl.get();
		return (url == null) ? "" : url.trim().replaceAll("/+$", "");
	}

	private static void ownerInvite(Connection connection, Map<String, String> options, long now, String base,
			PrintStream out) throws SQLException {
		String project = options.get("project");
		String label = single(connection, "SELECT label FROM projects WHERE `key` = ? FOR UPDATE", project);
		if (label == null) {
			String wanted = options.get("label");
			if (wanted == null || wanted.isBlank()) {
				throw new Rejection("프로젝트 '" + project + "'가 없다. 새로 만들려면 --label에 프로젝트 이름을 적는다.", "");
			}
			String from = options.getOrDefault("from", "_template");
			if (single(connection, "SELECT label FROM projects WHERE `key` = ?", from) == null) {
				throw new Rejection("역할과 종류를 복사해 올 프로젝트 '" + from + "'가 없다.", "");
			}
			update(connection, ProjectSql.INSERT_PROJECT, project, wanted.trim(), now);
			update(connection, ProjectSql.COPY_ROLES, project, BY, now, from);
			update(connection, ProjectSql.COPY_KINDS, project, BY, now, from);
			update(connection, ProjectSql.ROLES_HISTORY, project);
			update(connection, ProjectSql.KINDS_HISTORY, project);
			out.println("프로젝트 " + project + "(" + wanted.trim() + ")를 만들었다. 역할과 종류는 " + from + "에서 복사했다.");
		}
		else if (options.containsKey("label")) {
			throw new Rejection("프로젝트 '" + project + "'는 이미 있다(" + label + "). --label을 빼고 다시 한다.", "");
		}
		String email = options.get("email");
		int canceled = update(connection, "UPDATE invites SET status = 'canceled', ended_at = GREATEST(?, created_at) "
				+ "WHERE project = ? AND email = ? AND status = 'pending'", now, project, email);
		if (canceled > 0) {
			out.println("같은 메일의 열려 있던 초대를 취소했다.");
		}
		String value = Tokens.random();
		update(connection, "INSERT INTO invites(project, email, role, name, token_hash, created_by_user, created_at, expires_at) "
				+ "VALUES (?,?,'owner',?,?,NULL,?,?)", project, email, options.get("name"), Tokens.hash(value), now,
				now + INVITE_LIFE);
		out.println();
		out.println(email + "에게 줄 주인 자리 초대 링크다. 지금 한 번만 보여 준다. 7일 안에 한 번만 쓴다.");
		out.println();
		out.println("  " + (base.isEmpty() ? "(서버 주소)" : base) + "/invite/" + value);
		out.println();
		out.println("그 메일의 구글 계정으로 로그인해 수락하면 주인이 된다. 지금 주인이 있으면 승인자가 된다.");
		if (options.containsKey("name")) {
			out.println("수락하면 " + options.get("name") + " 이름의 옛 토큰과 기록이 그 사람에게 이어진다.");
		}
	}

	private static Map<String, String> parse(String[] args) {
		Map<String, String> options = new HashMap<>();
		for (int i = 1; i < args.length; i++) {
			String arg = args[i];
			if (arg.equals("--" + PURGE)) {
				options.put(PURGE, "");
			}
			else if (arg.equals("--project") || arg.equals("--name") || arg.equals("--label") || arg.equals("--from")
					|| arg.equals("--email") || arg.equals("--confirm")) {
				if (i + 1 >= args.length) {
					throw new Rejection(arg + " 뒤에 값이 없다.", "");
				}
				options.put(arg.substring(2), args[++i]);
			}
			else {
				throw new Rejection("모르는 옵션이다(" + arg + ").", "");
			}
		}
		if (options.containsKey(PURGE)) {
			for (String option : options.keySet()) {
				if (!List.of(PURGE, "project", "confirm").contains(option)) {
					throw new Rejection("--purge-closed와 --" + option + "는 같이 쓰지 않는다.", "");
				}
			}
			if (options.containsKey("confirm") && !options.get("confirm").equals(options.get("project"))) {
				throw new Rejection("--confirm에는 --project와 같은 키를 적는다.", "");
			}
			return options;
		}
		if (options.containsKey("confirm")) {
			throw new Rejection("--confirm은 --purge-closed와 같이 쓴다.", "");
		}
		if (!options.containsKey("project") || !options.containsKey("email")) {
			throw new Rejection("--project와 --email이 있어야 한다.", "");
		}
		return options;
	}

	private static String single(Connection connection, String sql, String value) throws SQLException {
		try (PreparedStatement statement = connection.prepareStatement(sql)) {
			statement.setString(1, value);
			try (ResultSet rs = statement.executeQuery()) {
				return rs.next() ? rs.getString(1) : null;
			}
		}
	}

	private static int update(Connection connection, String sql, Object... values) throws SQLException {
		try (PreparedStatement statement = connection.prepareStatement(sql)) {
			for (int i = 0; i < values.length; i++) {
				statement.setObject(i + 1, values[i]);
			}
			return statement.executeUpdate();
		}
	}

}
