package garlic.skillsuggest.dto;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * GitHub 저장소 안의 스킬 파일 하나. 이름과 경로는 GitHub가 쓰는 글자만 받는다.
 * 경로는 SKILL.md로 끝나고, ..나 빈 조각이 없다.
 */
public record SkillSource(String owner, String repo, String path) {

	public static final String FILE = "SKILL.md";

	public static final int PATH_MAX = 300;

	private static final Pattern NAME = Pattern.compile("(?!\\.+$)[A-Za-z0-9_.-]{1,100}");

	private static final Pattern SEGMENT = Pattern.compile("(?!\\.+$)[A-Za-z0-9_.@+-]{1,100}");

	/** owner/name 모양의 저장소와 파일 경로를 읽는다. 틀리면 빈 값이다. */
	public static Optional<SkillSource> parse(String ownerAndRepo, String path) {
		if (ownerAndRepo == null || path == null) {
			return Optional.empty();
		}
		String[] parts = ownerAndRepo.strip().split("/", -1);
		if (parts.length != 2) {
			return Optional.empty();
		}
		return of(parts[0], parts[1], path.strip());
	}

	public static Optional<SkillSource> of(String owner, String repo, String path) {
		if (owner == null || repo == null || path == null || !NAME.matcher(owner).matches()
				|| !NAME.matcher(repo).matches() || path.length() > PATH_MAX
				|| !(path.equals(FILE) || path.endsWith("/" + FILE))) {
			return Optional.empty();
		}
		for (String segment : path.split("/", -1)) {
			if (!SEGMENT.matcher(segment).matches()) {
				return Optional.empty();
			}
		}
		return Optional.of(new SkillSource(owner, repo, path));
	}

	public String fullName() {
		return this.owner + "/" + this.repo;
	}

	/** 커밋에 고정한 파일 주소. */
	public String url(String commit) {
		return "https://github.com/" + fullName() + "/blob/" + commit + "/" + this.path;
	}

	/** 다른 세팅 본문에 이 스킬이 이미 적혔는지 볼 때 쓴다. 대소문자는 가리지 않는다. */
	public boolean mentionedIn(String body) {
		if (body == null) {
			return false;
		}
		String text = body.toLowerCase(Locale.ROOT);
		return text.contains("github.com/" + fullName().toLowerCase(Locale.ROOT) + "/")
				&& text.contains(this.path.toLowerCase(Locale.ROOT));
	}

}
