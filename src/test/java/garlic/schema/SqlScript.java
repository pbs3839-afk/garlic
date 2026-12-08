package garlic.schema;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import org.junit.jupiter.api.DynamicTest;

/**
 * 연결 하나로 SQL을 차례로 보내고, 문장마다 들어갔는지 거절됐는지를 적어 둔다.
 *
 * <p>SQLite 때의 Python 시험(test_schema.py, test_claims.py)에 있던 expect와 check를 옮긴 것이다.
 * 앞 문장이 만든 상태를 뒤 문장이 쓰기 때문에 순서대로 다 돌린 뒤, 결과를 한 건씩 JUnit 시험으로 내놓는다.
 */
public final class SqlScript implements AutoCloseable {

	public record Stmt(String sql, Object... args) implements Supplier<Stmt> {

		@Override
		public Stmt get() {
			return this;
		}

	}

	@FunctionalInterface
	public interface Action {

		void run() throws SQLException;

	}

	private record Result(String label, boolean passed, String detail) {
	}

	private static final Pattern NAMED = Pattern.compile(":(key|label|from|by|now)\\b");

	private final Connection connection;

	private final List<Result> results = new ArrayList<>();

	public SqlScript(DataSource dataSource) throws SQLException {
		this.connection = dataSource.getConnection();
	}

	/** 들어가야 하는 문장. */
	public void pass(String label, String sql, Object... args) {
		record(label, false, sql, args);
	}

	public void pass(String label, Supplier<Stmt> statement) {
		Stmt stmt = statement.get();
		record(label, false, stmt.sql(), stmt.args());
	}

	/** 거절돼야 하는 문장. */
	public void reject(String label, String sql, Object... args) {
		record(label, true, sql, args);
	}

	public void reject(String label, Supplier<Stmt> statement) {
		Stmt stmt = statement.get();
		record(label, true, stmt.sql(), stmt.args());
	}

	/** 조회 결과가 기대한 값과 같은지. */
	public void check(String label, Object got, Object want) {
		this.results.add(new Result(label, Objects.equals(got, want), "나온 값 " + got + ", 기대한 값 " + want));
	}

	/** 결과를 적지 않고 그냥 실행한다. 거절되면 예외가 난다. */
	public void execute(String sql, Object... args) throws SQLException {
		try (PreparedStatement statement = prepare(sql, args)) {
			statement.execute();
		}
	}

	/** 여러 문장을 한 묶음으로 보낸다. 하나라도 거절되면 전부 되돌린다. */
	public void inTransaction(Action action) throws SQLException {
		this.connection.setAutoCommit(false);
		try {
			action.run();
			this.connection.commit();
		}
		catch (SQLException e) {
			this.connection.rollback();
		}
		finally {
			this.connection.setAutoCommit(true);
		}
	}

	/** 모든 줄. 정수는 Long으로 맞춘다. */
	public List<List<Object>> rows(String sql, Object... args) {
		try (PreparedStatement statement = prepare(sql, args); ResultSet rs = statement.executeQuery()) {
			int columns = rs.getMetaData().getColumnCount();
			List<List<Object>> rows = new ArrayList<>();
			while (rs.next()) {
				List<Object> row = new ArrayList<>();
				for (int i = 1; i <= columns; i++) {
					Object value = rs.getObject(i);
					row.add((value instanceof Integer n) ? Long.valueOf(n) : value);
				}
				rows.add(row);
			}
			return rows;
		}
		catch (SQLException e) {
			throw new IllegalStateException(e);
		}
	}

	/** 첫 줄. 없으면 null. */
	public List<Object> row(String sql, Object... args) {
		List<List<Object>> rows = rows(sql, args);
		return rows.isEmpty() ? null : rows.get(0);
	}

	/** 줄마다 첫 칸. */
	public List<Object> column(String sql, Object... args) {
		return rows(sql, args).stream().map(row -> row.get(0)).toList();
	}

	/** 첫 줄의 첫 칸. */
	public Object value(String sql, Object... args) {
		return row(sql, args).get(0);
	}

	public long number(String sql, Object... args) {
		return (Long) value(sql, args);
	}

	/**
	 * scripts/new_project.sql 을 그대로 읽어 프로젝트를 만든다. TestDb.newProject와 같은 일을 하지만,
	 * 이 연결로 보내고 문장마다 시각을 새로 받는다. 규칙 시험이 시각의 순서에 기대기 때문이다.
	 */
	public void newProject(String key, String label, String from, String by, LongSupplier now) throws SQLException {
		Connection connection = this.connection;
		String script;
		try {
			script = Files.readString(Path.of("scripts/new_project.sql"), StandardCharsets.UTF_8);
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		for (String part : script.split(";")) {
			if (!part.contains("INSERT")) {
				continue;
			}
			String sql = part.substring(part.indexOf("INSERT"));
			long time = now.getAsLong();
			List<Object> args = new ArrayList<>();
			Matcher matcher = NAMED.matcher(sql);
			while (matcher.find()) {
				args.add(switch (matcher.group(1)) {
					case "key" -> key;
					case "label" -> label;
					case "from" -> from;
					case "by" -> by;
					default -> time;
				});
			}
			try (PreparedStatement statement = connection.prepareStatement(matcher.replaceAll("?"))) {
				bind(statement, args.toArray());
				statement.execute();
			}
		}
	}

	/** 적어 둔 결과를 한 건씩 시험으로 내놓는다. 건수가 Python 시험과 다르면 여기서 멈춘다. */
	public List<DynamicTest> tests(int expectedCount) {
		assertThat(this.results).as("옮긴 시험 건수").hasSize(expectedCount);
		return this.results.stream()
			.map(result -> DynamicTest.dynamicTest(result.label(),
					() -> assertThat(result.passed()).as(result.label() + ": " + result.detail()).isTrue()))
			.toList();
	}

	@Override
	public void close() throws SQLException {
		this.connection.close();
	}

	private void record(String label, boolean shouldFail, String sql, Object... args) {
		String error = null;
		try {
			execute(sql, args);
		}
		catch (SQLException e) {
			error = e.getMessage();
		}
		boolean failed = (error != null);
		this.results.add(new Result(label, failed == shouldFail,
				failed ? "들어가야 하는데 거절됐다: " + error : "거절돼야 하는데 들어갔다"));
	}

	private PreparedStatement prepare(String sql, Object... args) throws SQLException {
		PreparedStatement statement = this.connection.prepareStatement(sql);
		bind(statement, args);
		return statement;
	}

	private static void bind(PreparedStatement statement, Object... args) throws SQLException {
		for (int i = 0; i < args.length; i++) {
			statement.setObject(i + 1, args[i]);
		}
	}

}
