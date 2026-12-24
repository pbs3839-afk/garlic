package garlic.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/** compose.yaml은 서버에 넘길 환경 변수를 하나씩 적는다. 빠지면 서버의 .env에 값을 넣어도 서버에 닿지 않는다. */
class ComposeEnvTest {

	private static final Pattern READ = Pattern.compile("(?:\\$\\{|\")(GARLIC_[A-Z0-9_]+)");

	/** 배포에서 일부러 넘기지 않는 것. 새 환경 변수를 더하면 compose.yaml에 넣거나 까닭과 함께 여기에 적는다. */
	private static final Map<String, String> NOT_PASSED = Map.ofEntries(
			Map.entry("GARLIC_TOKENS", "이제 쓰지 않는다. 남아 있으면 경고만 한다"),
			Map.entry("GARLIC_ADMIN_TOKENS", "이제 쓰지 않는다. 남아 있으면 경고만 한다"),
			Map.entry("GARLIC_TOKEN", "서버가 읽는 값이 아니라 안내 문장에 나오는 에이전트 쪽 이름이다"),
			Map.entry("GARLIC_FAKE_LOGIN", "가짜 로그인은 시험과 로컬에서만 켠다"),
			Map.entry("GARLIC_RELEASE_FILE", "Dockerfile이 정한다"),
			Map.entry("GARLIC_MANAGEMENT_PORT", "prometheus.yml과 compose.yaml이 기본값 8081을 쓴다"),
			Map.entry("GARLIC_LIMIT_WINDOW", "기본값을 쓴다"), Map.entry("GARLIC_LIMIT_BLOCK", "기본값을 쓴다"),
			Map.entry("GARLIC_SESSION_LIFE", "기본값을 쓴다. 개인정보 안내에 기간이 적혀 있다"),
			Map.entry("GARLIC_INVITE_LIFE", "기본값을 쓴다"), Map.entry("GARLIC_SEARCH_TIMEOUT", "기본값을 쓴다"),
			Map.entry("GARLIC_SEARCH_DOWN_TIME", "기본값을 쓴다"), Map.entry("GARLIC_SETTING_WATCH", "기본값을 쓴다"),
			Map.entry("GARLIC_SETTING_WATCH_DELAY", "기본값을 쓴다"),
			Map.entry("GARLIC_SETTING_WATCH_INITIAL_DELAY", "기본값을 쓴다"),
			Map.entry("GARLIC_SETTING_WATCH_REFRESH", "기본값을 쓴다"));

	@Test
	void 서버가_읽는_환경_변수는_compose가_넘기거나_일부러_뺀_것이다() throws IOException {
		Set<String> passed = passed().keySet();
		Set<String> missing = new TreeSet<>(read());
		missing.removeAll(passed);
		assertThat(missing).isEqualTo(new TreeSet<>(NOT_PASSED.keySet()));
	}

	@Test
	void compose가_넘기는_GARLIC_환경_변수는_서버가_읽는_것이다() throws IOException {
		assertThat(passed().keySet().stream().filter(name -> name.startsWith("GARLIC_"))).isSubsetOf(read());
	}

	/** 비워 둔 토큰은 빈 값으로, 하루 한도는 코드의 기본값과 같은 수로 넘어간다. */
	@Test
	void 넣지_않은_토큰과_한도는_기본값으로_넘긴다() throws IOException {
		Map<String, Object> passed = passed();
		assertThat(passed).containsEntry("GARLIC_GITHUB_TOKEN", "${GARLIC_GITHUB_TOKEN:-}");
		String properties = Files.readString(Path.of("src/main/resources/application.properties"), StandardCharsets.UTF_8);
		for (String kind : List.of("signups", "projects", "items", "logs", "tasks", "claims")) {
			String name = "GARLIC_" + kind.toUpperCase() + "_PER_DAY";
			String value = (String) passed.get(name);
			assertThat(value).as(name).matches("\\$\\{" + name + ":-\\d+}");
			assertThat(properties).contains("garlic.limits." + kind + "-per-day=" + value.replace(":-", ":") + "\n");
		}
	}

	private static Set<String> read() throws IOException {
		Set<String> names = new TreeSet<>();
		try (Stream<Path> files = Files.walk(Path.of("src/main"))) {
			for (Path file : files.filter(path -> path.toString().matches(".*\\.(java|properties)")).toList()) {
				Files.readAllLines(file, StandardCharsets.UTF_8)
					.stream()
					.filter(line -> !line.startsWith("#"))
					.flatMap(line -> READ.matcher(line).results())
					.forEach(match -> names.add(match.group(1)));
			}
		}
		return names;
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> passed() throws IOException {
		try (Reader reader = Files.newBufferedReader(Path.of("deploy", "compose.yaml"), StandardCharsets.UTF_8)) {
			Map<String, Object> compose = new Yaml().load(reader);
			Map<String, Object> services = (Map<String, Object>) compose.get("services");
			return (Map<String, Object>) ((Map<String, Object>) services.get("garlic")).get("environment");
		}
	}

}
