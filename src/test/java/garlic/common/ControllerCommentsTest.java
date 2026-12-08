package garlic.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

class ControllerCommentsTest {

	private static final Pattern MAPPING = Pattern.compile("^\t@(Get|Post|Put|Patch|Delete|Request)Mapping\\b.*");

	private static final Pattern COMMENT = Pattern.compile("^\t// \\S.*");

	@Test
	void 컨트롤러의_주소마다_바로_위에_한_줄_주석이_있다() throws IOException {
		List<Path> controllers;
		try (Stream<Path> files = Files.walk(Path.of("src/main/java/garlic"))) {
			controllers = files.filter(f -> f.getParent().getFileName().toString().equals("controller"))
				.filter(f -> f.getFileName().toString().endsWith(".java"))
				.sorted()
				.toList();
		}
		assertThat(controllers).isNotEmpty();
		List<String> missing = new ArrayList<>();
		int mappings = 0;
		for (Path file : controllers) {
			List<String> lines = Files.readAllLines(file);
			for (int i = 0; i < lines.size(); i++) {
				if (!MAPPING.matcher(lines.get(i)).matches()) {
					continue;
				}
				mappings++;
				if (i == 0 || !COMMENT.matcher(lines.get(i - 1)).matches()) {
					missing.add(file + ":" + (i + 1));
				}
			}
		}
		assertThat(mappings).isPositive();
		assertThat(missing).as("주소 바로 위에 `// 하는 일` 한 줄 주석을 단다").isEmpty();
	}

}
