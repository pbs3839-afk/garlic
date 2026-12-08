package garlic.common;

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

class RepositoryImportTest {

	private static final Pattern PACKAGE = Pattern.compile("^package\\s+([\\w.]+)\\s*;\\s*$");

	private static final Pattern IMPORT = Pattern.compile("^import\\s+(?:static\\s+)?([\\w.]+)(?:\\.\\*)?\\s*;\\s*$");

	private static final List<String> ALLOWED = List.of(
			"src/main/java/garlic/brief/tool/BriefTool.java garlic.brief.repository.BriefRepository",
			"src/main/java/garlic/brief/tool/BriefTool.java garlic.claim.repository.ClaimRepository",
			"src/main/java/garlic/brief/tool/BriefTool.java garlic.project.repository.ProjectRepository",
			"src/main/java/garlic/brief/tool/BriefTool.java garlic.task.repository.TaskRepository",
			"src/main/java/garlic/claim/tool/ClaimAreaTool.java garlic.claim.repository.ClaimRepository",
			"src/main/java/garlic/claim/tool/ClaimAreaTool.java garlic.project.repository.ProjectRepository",
			"src/main/java/garlic/claim/tool/ClaimAreaTool.java garlic.task.repository.TaskRepository",
			"src/main/java/garlic/claim/tool/ReleaseAreaTool.java garlic.claim.repository.ClaimRepository",
			"src/main/java/garlic/item/tool/AddItemTool.java garlic.item.repository.ItemRepository",
			"src/main/java/garlic/item/tool/AddItemTool.java garlic.project.repository.ProjectRepository",
			"src/main/java/garlic/item/tool/GetItemTool.java garlic.item.repository.ItemRepository",
			"src/main/java/garlic/item/tool/ListSettingsTool.java garlic.item.repository.ItemRepository",
			"src/main/java/garlic/item/tool/ListSettingsTool.java garlic.project.repository.ProjectRepository",
			"src/main/java/garlic/item/tool/RetireItemTool.java garlic.item.repository.ItemRepository",
			"src/main/java/garlic/item/tool/RetireItemTool.java garlic.project.repository.ProjectRepository",
			"src/main/java/garlic/item/tool/SearchItemsTool.java garlic.item.repository.ItemRepository",
			"src/main/java/garlic/item/tool/SearchItemsTool.java garlic.project.repository.ProjectRepository",
			"src/main/java/garlic/task/tool/CreateTaskTool.java garlic.member.repository.SeatRepository",
			"src/main/java/garlic/task/tool/CreateTaskTool.java garlic.project.repository.ProjectRepository",
			"src/main/java/garlic/task/tool/CreateTaskTool.java garlic.task.repository.TaskRepository",
			"src/main/java/garlic/task/tool/TakeTaskTool.java garlic.member.repository.SeatRepository",
			"src/main/java/garlic/task/tool/TakeTaskTool.java garlic.project.repository.ProjectRepository",
			"src/main/java/garlic/task/tool/TakeTaskTool.java garlic.task.repository.TaskRepository",
			"src/main/java/garlic/worklog/tool/LogWorkTool.java garlic.claim.repository.ClaimRepository",
			"src/main/java/garlic/worklog/tool/LogWorkTool.java garlic.item.repository.ItemRepository",
			"src/main/java/garlic/worklog/tool/LogWorkTool.java garlic.project.repository.ProjectRepository",
			"src/main/java/garlic/worklog/tool/LogWorkTool.java garlic.worklog.repository.WorkLogRepository");

	@Test
	void 컨트롤러와_도구는_저장소를_가져오지_않는다() throws IOException {
		List<Path> entryPoints = new ArrayList<>();
		List<String> found = new ArrayList<>();
		try (Stream<Path> files = Files.walk(Path.of("src/main/java/garlic"))) {
			for (Path file : files.filter(path -> path.getFileName().toString().endsWith(".java")).sorted().toList()) {
				List<String> lines = Files.readAllLines(file);
				if (!isEntryPoint(lines)) {
					continue;
				}
				entryPoints.add(file);
				String path = file.toString().replace('\\', '/');
				for (String line : lines) {
					String imported = repositoryImport(line);
					if (imported != null) {
						found.add(path + " " + imported);
					}
				}
			}
		}
		assertThat(entryPoints).isNotEmpty();
		List<String> added = new ArrayList<>(found);
		List<String> removed = new ArrayList<>(ALLOWED);
		for (String line : ALLOWED) {
			added.remove(line);
		}
		for (String line : found) {
			removed.remove(line);
		}
		assertThat(added).as("허용 목록에 없는 repository import").isEmpty();
		assertThat(removed).as("소스에서 빠진 import. 허용 목록에서 뺀다").isEmpty();
	}

	private static boolean isEntryPoint(List<String> lines) {
		for (String line : lines) {
			Matcher matcher = PACKAGE.matcher(line);
			if (!matcher.matches()) {
				continue;
			}
			for (String part : matcher.group(1).split("\\.")) {
				if (part.equals("controller") || part.equals("tool")) {
					return true;
				}
			}
			return false;
		}
		return false;
	}

	private static String repositoryImport(String line) {
		Matcher matcher = IMPORT.matcher(line);
		if (!matcher.matches()) {
			return null;
		}
		String type = matcher.group(1);
		boolean repository = false;
		for (String part : type.split("\\.")) {
			if (part.equals("repository")) {
				repository = true;
				break;
			}
		}
		if (!repository) {
			return null;
		}
		if (line.replace(" ", "").contains(".*;")) {
			return type + ".*";
		}
		return type;
	}

}
