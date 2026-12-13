package garlic.skillsuggest.dto;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * GitHub 저장소 안의 스킬 파일 하나. 이름과 경로는 GitHub가 쓰는 글자만 받는다.
 * 경로는 SKILL.md로 끝나고, ..나 빈 조각이 없다. GitHub는 owner와 repo의 대소문자를 가리지 않으니 소문자로 둔다.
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
		return Optional.of(new SkillSource(owner.toLowerCase(Locale.ROOT), repo.toLowerCase(Locale.ROOT), path));
	}

	public String fullName() {
		return this.owner + "/" + this.repo;
	}

	/** 커밋에 고정한 파일 주소. */
	public String url(String commit) {
		return "https://github.com/" + fullName() + "/blob/" + commit + "/" + this.path;
	}

	/**
	 * 다른 세팅 본문에 이 스킬이 이미 적혔는지 본다. 저장소 주소 뒤의 경로가 이 스킬의 폴더나 파일과 통째로 같아야 한다.
	 * 루트 스킬은 저장소 주소만 적혀 있어도 적힌 것으로 본다.
	 */
	public boolean mentionedIn(String body) {
		return body != null && mention().matcher(body).find();
	}

	private Pattern mention() {
		String repo = Pattern.quote(this.owner) + "/" + Pattern.quote(this.repo);
		String end = "(?![\\w/-]|\\.\\w)";
		String ref = "[^/\\s]+";
		String file = Pattern.quote(FILE);
		if (this.path.equals(FILE)) {
			return Pattern.compile("github\\.com/" + repo + "(?:\\.git)?(?:/(?:blob|tree)/" + ref + "(?:/" + file + ")?)?" + end
					+ "|raw\\.githubusercontent\\.com/" + repo + "/" + ref + "/" + file + end, Pattern.CASE_INSENSITIVE);
		}
		String dir = Pattern.quote(this.path.substring(0, this.path.length() - FILE.length() - 1));
		return Pattern.compile("github\\.com/" + repo + "/(?:blob|tree)/" + ref + "/" + dir + "(?:/" + file + ")?/?" + end
				+ "|raw\\.githubusercontent\\.com/" + repo + "/" + ref + "/" + dir + "/" + file + end,
				Pattern.CASE_INSENSITIVE);
	}

}
