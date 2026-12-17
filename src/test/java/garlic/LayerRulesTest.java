package garlic;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * 기능 폴더 안의 계층 규칙을 글 대신 시험으로 지킨다. 오롯 백엔드 CLAUDE.md의 "Controller는 검증과 응답만 한다"와 같은 규칙이다.
 *
 * <p>controller는 주소를 받아 service를 부르고 dto를 돌려준다. repository, entity, MCP 도구(tool)를 직접 쓰지 않는다.
 * controller 아닌 계층은 controller를 쓰지 않는다.
 */
class LayerRulesTest {

	private static final Path ROOT = Path.of("src/main/java/garlic");

	@Test
	void controller는_repository_entity_tool을_쓰지_않는다() throws IOException {
		assertThat(uses("controller", "repository|entity|tool")).isEmpty();
	}

	@Test
	void controller_아닌_계층은_controller를_쓰지_않는다() throws IOException {
		assertThat(uses("service|tool|repository|entity|dto", "controller")).isEmpty();
	}

	/** from 계층 폴더의 파일 가운데 다른 기능의 to 계층(garlic.기능.to.)을 가리키는 줄. 같은 폴더 안의 이름은 import 없이 쓰여 여기 걸리지 않는다. */
	private static List<String> uses(String from, String to) throws IOException {
		Pattern folder = Pattern.compile("/(" + from + ")/[^/]+\\.java$");
		Pattern target = Pattern.compile("\\bgarlic\\.[a-z]+\\.(" + to + ")\\.");
		List<String> found = new ArrayList<>();
		try (Stream<Path> files = Files.walk(ROOT)) {
			for (Path file : files.filter(p -> folder.matcher(p.toString().replace('\\', '/')).find()).toList()) {
				List<String> lines = Files.readAllLines(file);
				for (int at = 0; at < lines.size(); at++) {
					String line = lines.get(at);
					if (!line.startsWith("package ") && target.matcher(line).find()) {
						found.add(ROOT.relativize(file) + ":" + (at + 1) + " " + line.trim());
					}
				}
			}
		}
		return found;
	}

}
