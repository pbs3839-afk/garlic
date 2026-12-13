package garlic.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

class ComposeLogsTest {

	private static final Path COMPOSE = Path.of("deploy", "compose.yaml");

	private static final Map<String, Object> ROTATED = Map.of("driver", "json-file", "options",
			Map.of("max-size", "20m", "max-file", "5"));

	/**
	 * 모니터링 컨테이너와 검색 서버. 모니터링은 사용자의 요청을 받지 않고, 검색 서버는 요청 본문을 로그에 남기지 않는다. 켰을 때만 뜨고 더 작게
	 * 돈다.
	 */
	private static final Map<String, Object> MONITORING_ROTATED = Map.of("driver", "json-file", "options",
			Map.of("max-size", "10m", "max-file", "3"));

	@Test
	void 컨테이너_셋의_로그는_20MB_파일_5개까지만_남는다() throws IOException {
		Map<String, Object> services = services();
		assertThat(services).containsOnlyKeys("mysql", "garlic", "nginx", "prometheus", "alertmanager", "node-exporter",
				"grafana", "search");
		for (String name : new String[] { "mysql", "garlic", "nginx" }) {
			Map<?, ?> service = (Map<?, ?>) services.get(name);
			assertThat(service.get("logging")).as(name).isEqualTo(ROTATED);
			assertThat(service.get("profiles")).as(name).isNull();
		}
		for (String name : new String[] { "prometheus", "alertmanager", "node-exporter", "grafana", "search" }) {
			Map<?, ?> service = (Map<?, ?>) services.get(name);
			assertThat(service.get("logging")).as(name).isEqualTo(MONITORING_ROTATED);
			assertThat(service.get("profiles")).as(name + "는 켰을 때만 뜬다").isNotNull();
		}
	}

	@Test
	void 서버가_읽지_않는_환경_변수는_넘기지_않는다() throws IOException {
		assertThat(Files.readString(COMPOSE, StandardCharsets.UTF_8)).doesNotContain("GARLIC_CREATOR_EMAILS");
		assertThat(Files.readString(Path.of("deploy", "env.example"), StandardCharsets.UTF_8))
			.doesNotContain("GARLIC_CREATOR_EMAILS");
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> services() throws IOException {
		try (Reader reader = Files.newBufferedReader(COMPOSE, StandardCharsets.UTF_8)) {
			Map<String, Object> compose = new Yaml().load(reader);
			return (Map<String, Object>) compose.get("services");
		}
	}

}
