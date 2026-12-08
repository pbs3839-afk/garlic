package garlic.settingwatch;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import javax.sql.DataSource;

import garlic.TestDb;
import garlic.settingwatch.service.RemoteRelease;
import garlic.settingwatch.service.SettingWatch;
import garlic.settingwatch.service.WatchOutcome;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(properties = "garlic.tokens=")
class SettingWatchGrantTest {

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.useSplitAccounts(registry);
	}

	@Autowired
	private DataSource dataSource;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private SettingWatch watch;

	@Test
	void 서버_계정은_확인_결과를_고치고_줄은_지우지_못한다() throws Exception {
		TestDb.newProject(this.dataSource, "grant", "권한");
		long now = System.currentTimeMillis();
		this.jdbc.update("INSERT INTO items(project,title,kind,status,summary,body,author,via,approved_by,approved_at,"
				+ "created_at,updated_at,updated_by,updated_via) VALUES ('grant','권한 스킬','setting','valid','요약',?,"
				+ "'kim','agent','lee',?,?,?,'lee','human')", "출처: https://github.com/acme/skill\n버전: 0.6.15", now, now,
				now);
		long id = this.jdbc.queryForObject("SELECT id FROM items WHERE project='grant'", Long.class);
		this.jdbc.update("INSERT INTO item_roles(item_id, project, role) VALUES (?,'grant','common')", id);

		this.watch.refresh((owner, repo) -> new RemoteRelease("v0.7.0", "https://github.com/acme/skill/releases/tag/v0.7.0"));

		assertThat(this.jdbc.queryForObject("SELECT outcome FROM setting_watches WHERE item_id=?", String.class, id))
			.isEqualTo(WatchOutcome.NEWER);
		assertThat(errorCode("DELETE FROM setting_watches WHERE item_id=" + id)).isEqualTo(1142);
		assertThat(errorCode("UPDATE setting_watches SET item_id=item_id WHERE item_id=" + id)).isEqualTo(1143);
	}

	private int errorCode(String sql) throws SQLException {
		try (Connection connection = this.dataSource.getConnection(); Statement statement = connection.createStatement()) {
			statement.execute(sql);
			return 0;
		}
		catch (SQLException e) {
			return e.getErrorCode();
		}
	}

}
