package garlic.project.dto;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

public record ProjectPathsDto(List<String> repos, List<PartPathDto> partPaths) {

	public static final ProjectPathsDto EMPTY = new ProjectPathsDto(List.of(), List.of());

	public static ProjectPathsDto decode(String repos, String partPaths) {
		List<String> repoList = (repos == null || repos.isEmpty()) ? List.of() : List.of(repos.split("\n"));
		List<PartPathDto> paths = new ArrayList<>();
		if (partPaths != null && !partPaths.isEmpty()) {
			for (String line : partPaths.split("\n")) {
				int tab = line.indexOf('\t');
				if (tab > 0) {
					paths.add(new PartPathDto(line.substring(0, tab), line.substring(tab + 1)));
				}
			}
		}
		return new ProjectPathsDto(repoList, List.copyOf(paths));
	}

	public String reposText() {
		return this.repos.isEmpty() ? null : String.join("\n", this.repos);
	}

	public String partPathsText() {
		return this.partPaths.isEmpty() ? null
				: this.partPaths.stream().map(p -> p.path() + "\t" + p.role()).collect(Collectors.joining("\n"));
	}

}
