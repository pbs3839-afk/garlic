package garlic;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.sql.DataSource;

import garlic.auth.Tokens;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class TestTokens {

	private static final Map<String, String> BY_DATABASE = new ConcurrentHashMap<>();

	public TestTokens(@Value("${garlic.tokens:}") String members, @Value("${spring.datasource.url}") String url) {
		BY_DATABASE.put(url.substring(url.lastIndexOf('/') + 1), members);
	}

	static void seed(DataSource dataSource, String project) {
		try (Connection connection = dataSource.getConnection()) {
			String database;
			try (Statement statement = connection.createStatement();
					ResultSet rs = statement.executeQuery("SELECT DATABASE()")) {
				rs.next();
				database = rs.getString(1);
			}
			String members = BY_DATABASE.get(database);
			if (members == null || members.isBlank()) {
				return;
			}
			for (String line : members.split(",")) {
				String[] parts = line.trim().split(":");
				if (List.of(parts[2].trim().split("\\|")).contains(project)) {
					insert(connection, project, parts[0].trim(), parts[1].trim());
				}
			}
		}
		catch (SQLException e) {
			throw new IllegalStateException("시험용 토큰을 넣지 못했다: " + e.getMessage(), e);
		}
	}

	private static void insert(Connection connection, String project, String name, String token) throws SQLException {
		try (PreparedStatement statement = connection.prepareStatement(
				"INSERT INTO members(project,name,kind,token_hash,created_by,created_at) VALUES (?,?,'member',?,'test',?)")) {
			statement.setString(1, project);
			statement.setString(2, name);
			statement.setString(3, Tokens.hash(token));
			statement.setLong(4, System.currentTimeMillis());
			statement.executeUpdate();
		}
	}

}
