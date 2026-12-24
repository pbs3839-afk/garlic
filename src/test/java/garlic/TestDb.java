package garlic;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import org.testcontainers.mysql.MySQLContainer;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;

/**
 * 시험 클래스마다 빈 MySQL 데이터베이스를 하나씩 쓴다. 서버와 같은 변경 파일로 만들어진다.
 *
 * <p>MySQL 8.4 컨테이너를 한 번 띄워 모든 시험이 같이 쓴다. Docker가 켜져 있어야 한다.
 * 이미 떠 있는 MySQL을 쓰려면 환경 변수 GARLIC_TEST_MYSQL(호스트:포트), GARLIC_TEST_MYSQL_USER,
 * GARLIC_TEST_MYSQL_PASSWORD 를 넣는다. 그 계정은 데이터베이스와 트리거를 만들 수 있어야 한다.
 *
 * <p>쓰는 법: 시험 클래스에 {@code @DynamicPropertySource static void database(DynamicPropertyRegistry r) { TestDb.use(r); }}
 */
public final class TestDb {

	private static final String IMAGE = "mysql:8.4";

	private static final AtomicInteger COUNTER = new AtomicInteger();

	private static Server server;

	private record Server(String address, String user, String password) {

		String url(String database) {
			return "jdbc:mysql://" + this.address + "/" + database;
		}

	}

	private TestDb() {
	}

	public static synchronized void use(DynamicPropertyRegistry registry) {
		Server mysql = server();
		String database = "garlic_test_" + Long.toString(System.currentTimeMillis(), 36) + "_"
				+ COUNTER.incrementAndGet();
		try (Connection connection = DriverManager.getConnection(mysql.url(""), mysql.user(), mysql.password());
				Statement statement = connection.createStatement()) {
			statement.execute("CREATE DATABASE `" + database + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin");
			// 변경 파일(R_app_grants.sql)이 이 역할에 서버 계정의 권한을 준다. 계정 하나로 돌 때도 역할은 있어야 한다.
			statement.execute("CREATE ROLE IF NOT EXISTS 'garlic_app_role'");
		}
		catch (SQLException e) {
			throw new IllegalStateException("시험용 데이터베이스를 만들지 못했다: " + e.getMessage(), e);
		}
		registry.add("spring.datasource.url", () -> mysql.url(database));
		registry.add("spring.datasource.username", mysql::user);
		registry.add("spring.datasource.password", mysql::password);
		smallPool(registry);
	}

	/**
	 * 시험 클래스마다 Spring이 연결 묶음을 하나씩 들고 있어서, 기본값(10개)이면 시험 클래스가 늘 때 MySQL의 연결 한도(151)를 넘는다.
	 * 시험은 한 번에 연결을 몇 개만 쓰니 작게 둔다.
	 */
	private static void smallPool(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.hikari.maximum-pool-size", () -> "4");
		registry.add("spring.datasource.hikari.minimum-idle", () -> "1");
	}

	/** 계정을 나눈 데이터베이스에서 시험이 쓰는 것. 관리자 계정으로 무엇이 만들어졌는지 볼 때 쓴다. */
	public record Split(String database, String adminUrl, String adminUser, String adminPassword, String appUser,
			String appPassword, String migrateUser, String migratePassword) {

		public Connection admin() throws SQLException {
			return DriverManager.getConnection(this.adminUrl, this.adminUser, this.adminPassword);
		}

	}

	/**
	 * 계정을 나눈 데이터베이스를 쓴다. scripts/db_accounts.sql 을 그대로 읽어 계정 둘을 만든다. 서버는 읽기와 쓰기만 하는
	 * 계정으로 붙고, 변경 파일은 다른 계정이 적용한다. 데이터베이스와 계정의 이름만 시험마다 다르게 바꾼다.
	 *
	 * <p>MySQL 8.4는 바이너리 로그가 켜져 있어서, 관리자가 아닌 계정이 트리거를 만들려면 log_bin_trust_function_creators가
	 * 켜져 있어야 한다. 그 설정도 스크립트의 마지막 문장이 켠다.
	 */
	public static synchronized Split useSplitAccounts(DynamicPropertyRegistry registry) {
		Server mysql = server();
		String suffix = Long.toString(System.currentTimeMillis(), 36) + "_" + COUNTER.incrementAndGet();
		String database = "garlic_test_" + suffix;
		String migrateUser = "gm_" + suffix;
		String appUser = "ga_" + suffix;
		String script;
		try {
			script = Files.readString(Path.of("scripts/db_accounts.sql"), StandardCharsets.UTF_8);
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		script = script.lines().filter(line -> !line.startsWith("--")).collect(java.util.stream.Collectors.joining("\n"))
			.replace("`garlic`", "`" + database + "`")
			.replace("'garlic_migrate'", "'" + migrateUser + "'")
			.replace("'garlic_app'", "'" + appUser + "'");
		Map<String, String> passwords = new java.util.HashMap<>();
		try (Connection connection = DriverManager.getConnection(mysql.url(""), mysql.user(), mysql.password());
				Statement statement = connection.createStatement()) {
			for (String part : script.split(";")) {
				if (part.isBlank()) {
					continue;
				}
				// CREATE USER ... RANDOM PASSWORD 는 만든 비밀번호를 한 번 돌려준다.
				if (statement.execute(part)) {
					try (java.sql.ResultSet rs = statement.getResultSet()) {
						while (rs.next()) {
							passwords.put(rs.getString("user"), rs.getString("generated password"));
						}
					}
				}
			}
		}
		catch (SQLException e) {
			throw new IllegalStateException("계정을 나눈 시험용 데이터베이스를 만들지 못했다: " + e.getMessage(), e);
		}
		registry.add("spring.datasource.url", () -> mysql.url(database));
		registry.add("spring.datasource.username", () -> appUser);
		registry.add("spring.datasource.password", () -> passwords.get(appUser));
		registry.add("spring.flyway.user", () -> migrateUser);
		registry.add("spring.flyway.password", () -> passwords.get(migrateUser));
		smallPool(registry);
		return new Split(database, mysql.url(database), mysql.user(), mysql.password(), appUser,
				passwords.get(appUser), migrateUser, passwords.get(migrateUser));
	}

	/** scripts/new_project.sql 을 그대로 읽어 프로젝트를 만든다. 역할과 종류는 기본 틀에서 복사한다. 시험용 토큰도 같이 넣는다. */
	public static void newProject(DataSource dataSource, String key, String label) {
		String script;
		try {
			script = Files.readString(Path.of("scripts/new_project.sql"), StandardCharsets.UTF_8);
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(dataSource);
		Map<String, Object> params = Map.of("key", key, "label", label, "from", "_template", "by", "lead", "now",
				System.currentTimeMillis());
		for (String part : script.split(";")) {
			if (part.contains("INSERT")) {
				jdbc.update(part.substring(part.indexOf("INSERT")), params);
			}
		}
		// 시험 클래스가 적어 둔 토큰 가운데 이 프로젝트에 들어갈 수 있는 것을 넣는다.
		TestTokens.seed(dataSource, key);
	}

	/** 시험용 MySQL에 관리자 계정으로 붙는다. 서버 전체의 설정(일반 기록 같은 것)을 바꿀 때 쓴다. */
	public static Connection admin() throws SQLException {
		Server mysql = server();
		return DriverManager.getConnection(mysql.url(""), mysql.user(), mysql.password());
	}

	private static Server server() {
		if (server == null) {
			String address = System.getenv("GARLIC_TEST_MYSQL");
			if (address != null && !address.isBlank()) {
				server = new Server(address.trim(), System.getenv("GARLIC_TEST_MYSQL_USER"),
						System.getenv("GARLIC_TEST_MYSQL_PASSWORD"));
			}
			else {
				// 컨테이너는 시험이 끝나고 JVM이 내려가면 같이 지워진다.
				MySQLContainer container = new MySQLContainer(IMAGE).withUsername("root")
					.withPassword("test-only-root-password")
					.withCommand("--character-set-server=utf8mb4", "--collation-server=utf8mb4_0900_bin");
				container.start();
				server = new Server(container.getHost() + ":" + container.getMappedPort(3306), "root",
						"test-only-root-password");
			}
		}
		return server;
	}

}
