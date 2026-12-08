package garlic.common;

import garlic.project.repository.ProjectRepository;

public final class Pages {

	private static final int DEFAULT_LIMIT = 30;

	private static final int MAX_LIMIT = 100;

	private Pages() {
	}

	public static String knownRole(ProjectRepository settings, String project, String role) {
		String wanted = Inputs.optional(role);
		if (wanted != null && !settings.roleKeys(project).contains(wanted)) {
			throw ApiError.invalid("이 프로젝트에 없는 역할이에요(" + wanted + ").");
		}
		return wanted;
	}

	public static int from(Integer offset) {
		return (offset == null) ? 0 : Math.max(0, offset);
	}

	public static int count(Integer limit) {
		return (limit == null) ? DEFAULT_LIMIT : Math.max(1, Math.min(MAX_LIMIT, limit));
	}

}
