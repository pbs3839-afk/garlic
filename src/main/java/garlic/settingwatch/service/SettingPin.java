package garlic.settingwatch.service;

import java.net.URI;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 세팅 본문에서 GitHub 저장소 하나와 고정 버전을 읽는다. 둘 이상이거나 버전이 없으면 비운다.
 * 읽지 못해도 항목 자체는 그대로 둔다.
 */
public record SettingPin(String owner, String repo, String pinnedRaw, ReleaseVersion version) {

	// 주소에 쓰는 글자까지만 읽는다. 뒤에 붙은 조사, 쌍점, 마크다운의 백틱과 별표는 주소가 아니다
	private static final Pattern URL = Pattern.compile("https://github\\.com/[A-Za-z0-9_.~%+@/?#=&-]+", Pattern.CASE_INSENSITIVE);

	// 굵게와 코드 표시(**버전**: `1.2.3`)는 건너뛴다
	private static final Pattern VERSION_LINE = Pattern.compile(
			"(?i)(?:버전|version)[\\s*_`]*[:：][\\s*_`]*(v?\\d+(?:\\.\\d+){0,3}(?:-[0-9A-Za-z]+(?:\\.[0-9A-Za-z]+)*)?(?:\\+[0-9A-Za-z]+(?:\\.[0-9A-Za-z]+)*)?)(?![0-9A-Za-z+-]|\\.[0-9A-Za-z])");

	private static final Pattern NAME = Pattern.compile("(?!\\.+$)[A-Za-z0-9_.-]{1,100}");

	public static final int MAX_VERSION = 64;

	/**
	 * 세팅 본문에서 GitHub 저장소 주소와 버전 줄을 찾아 핀 하나로 읽는다.
	 *
	 * @param body 승인된 세팅 본문
	 * @return 저장소와 버전을 모두 찾으면 핀, 아니면 비어 있음
	 */
	public static Optional<SettingPin> parse(String body) {
		if (body == null || body.isBlank()) {
			return Optional.empty();
		}
		Set<String> repos = new LinkedHashSet<>();
		Set<String> tags = new LinkedHashSet<>();
		String owner = null;
		String repo = null;
		Matcher urls = URL.matcher(body);
		while (urls.find()) {
			Found found = read(trim(urls.group()));
			if (found == null) {
				continue;
			}
			// GitHub의 저장소 이름은 대소문자를 가리지 않는다
			String key = (found.owner + "/" + found.repo).toLowerCase(Locale.ROOT);
			repos.add(key);
			if (repos.size() > 1) {
				return Optional.empty();
			}
			owner = found.owner;
			repo = found.repo;
			if (found.tag != null) {
				tags.add(found.tag);
			}
		}
		if (owner == null) {
			return Optional.empty();
		}
		Set<String> lines = versionTokens(body);
		if (lines.size() > 1) {
			return Optional.empty();
		}
		String raw = lines.isEmpty() ? null : lines.iterator().next();
		if (raw == null && tags.size() == 1) {
			raw = tags.iterator().next();
		}
		if (raw == null || raw.length() > MAX_VERSION) {
			return Optional.empty();
		}
		Optional<ReleaseVersion> version = ReleaseVersion.parse(raw);
		if (version.isEmpty()) {
			return Optional.empty();
		}
		return Optional.of(new SettingPin(owner, repo, raw, version.get()));
	}

	private static Set<String> versionTokens(String body) {
		Set<String> found = new LinkedHashSet<>();
		Set<ReleaseVersion> versions = new LinkedHashSet<>();
		Matcher matcher = VERSION_LINE.matcher(body);
		while (matcher.find()) {
			String raw = matcher.group(1);
			if (ReleaseVersion.parse(raw).map(versions::add).orElse(true)) {
				found.add(raw);
			}
		}
		return found;
	}

	private static String trim(String raw) {
		String text = raw;
		while (!text.isEmpty() && ".,)]".indexOf(text.charAt(text.length() - 1)) >= 0) {
			text = text.substring(0, text.length() - 1);
		}
		return text;
	}

	private static Found read(String raw) {
		URI uri;
		try {
			uri = URI.create(raw);
		}
		catch (IllegalArgumentException e) {
			return null;
		}
		if (uri.getHost() == null || !uri.getHost().equalsIgnoreCase("github.com")) {
			return null;
		}
		String path = uri.getPath();
		if (path == null) {
			return null;
		}
		List<String> segs = List.of(path.split("/")).stream().filter(part -> !part.isEmpty()).toList();
		if (segs.size() < 2) {
			return null;
		}
		String owner = segs.get(0);
		String repo = segs.get(1);
		if (repo.endsWith(".git")) {
			repo = repo.substring(0, repo.length() - 4);
		}
		if (!NAME.matcher(owner).matches() || !NAME.matcher(repo).matches()) {
			return null;
		}
		if (segs.size() == 2) {
			return new Found(owner, repo, null);
		}
		if (segs.size() >= 5 && "releases".equals(segs.get(2)) && "tag".equals(segs.get(3))) {
			String tag = segs.get(4);
			return new Found(owner, repo, tag);
		}
		if (segs.size() >= 4 && ("tree".equals(segs.get(2)) || "blob".equals(segs.get(2)) || "commit".equals(segs.get(2)))) {
			return new Found(owner, repo, null);
		}
		return null;
	}

	private record Found(String owner, String repo, String tag) {
	}

}
