package garlic.task.service;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;

record DeployedRelease(String project, String repo, String commit, Set<Long> prs, Set<Long> closed) {

	static Optional<DeployedRelease> read(Path file) throws IOException {
		if (file == null || !Files.isRegularFile(file)) {
			return Optional.empty();
		}
		Properties properties = new Properties();
		try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			properties.load(reader);
		}
		String project = properties.getProperty("project", "").trim();
		if (project.isEmpty()) {
			throw new IllegalArgumentException(file + "에 project가 없다");
		}
		return Optional.of(new DeployedRelease(project, properties.getProperty("repo", "").trim(),
				properties.getProperty("commit", "").trim(), numbers(file, properties, "prs"),
				numbers(file, properties, "closed")));
	}

	private static Set<Long> numbers(Path file, Properties properties, String key) {
		Set<Long> numbers = new TreeSet<>();
		for (String part : properties.getProperty(key, "").split("[,\\s]+")) {
			if (part.isBlank()) {
				continue;
			}
			if (!part.matches("\\d{1,9}")) {
				throw new IllegalArgumentException(file + "의 " + key + "에 PR 번호가 아닌 것이 있다: " + part);
			}
			numbers.add(Long.parseLong(part));
		}
		return Set.copyOf(numbers);
	}

}
