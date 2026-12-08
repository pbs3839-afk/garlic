package garlic.item.entity;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

class ItemStatusLiteralsTest {

	private static final Pattern STRING = Pattern.compile("\"(?:\\\\.|[^\"\\\\])*\"");

	private static final Pattern STATUS = Pattern.compile("(?<![A-Za-z0-9_])(valid|review|retired)(?![A-Za-z0-9_])");

	@Test
	void 항목_상태_글자는_ItemStatus에만_있다() throws IOException {
		List<String> hits = new ArrayList<>();
		try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
			for (Path file : files.filter(path -> path.toString().endsWith(".java")).sorted().toList()) {
				if (file.getFileName().toString().equals("ItemStatus.java")) {
					continue;
				}
				List<String> lines = Files.readAllLines(file);
				for (int i = 0; i < lines.size(); i++) {
					Matcher matcher = STRING.matcher(lines.get(i));
					while (matcher.find()) {
						if (STATUS.matcher(matcher.group()).find()) {
							hits.add(file + ":" + (i + 1));
						}
					}
				}
			}
		}
		assertThat(hits).as("항목 상태 글자는 ItemStatus의 상수만 쓴다").isEmpty();
	}

}
