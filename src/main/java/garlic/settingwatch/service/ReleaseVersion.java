package garlic.settingwatch.service;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 릴리스 태그를 숫자로 비교한다. 앞의 v 하나와 + 뒤의 빌드는 비교에서 뺀다.
 * 프리릴리스는 같은 숫자의 정식 버전보다 작다.
 */
public record ReleaseVersion(List<Integer> numbers, String prerelease) implements Comparable<ReleaseVersion> {

	private static final Pattern TOKEN = Pattern.compile(
			"v?(\\d+(?:\\.\\d+){0,3})(?:-([0-9A-Za-z.]+))?(?:\\+[0-9A-Za-z.]+)?", Pattern.CASE_INSENSITIVE);

	public static Optional<ReleaseVersion> parse(String raw) {
		if (raw == null) {
			return Optional.empty();
		}
		Matcher matcher = TOKEN.matcher(raw.strip());
		if (!matcher.matches()) {
			return Optional.empty();
		}
		List<Integer> numbers = new ArrayList<>();
		for (String part : matcher.group(1).split("\\.")) {
			try {
				numbers.add(Integer.parseInt(part));
			}
			catch (NumberFormatException e) {
				return Optional.empty();
			}
		}
		String pre = matcher.group(2) == null ? "" : matcher.group(2);
		return Optional.of(new ReleaseVersion(List.copyOf(numbers), pre));
	}

	/** 프리릴리스(-rc.1, -beta 같은 꼬리)가 없는 정식 버전인지. */
	public boolean stable() {
		return this.prerelease.isEmpty();
	}

	/** 보여 주는 글. 앞의 v 하나만 뗀다. */
	public static String display(String raw) {
		if (raw != null && raw.length() > 1 && (raw.charAt(0) == 'v' || raw.charAt(0) == 'V')
				&& parse(raw.substring(1)).isPresent()) {
			return raw.substring(1);
		}
		return raw;
	}

	@Override
	public int compareTo(ReleaseVersion other) {
		int width = Math.max(this.numbers.size(), other.numbers.size());
		for (int i = 0; i < width; i++) {
			int left = i < this.numbers.size() ? this.numbers.get(i) : 0;
			int right = i < other.numbers.size() ? other.numbers.get(i) : 0;
			if (left != right) {
				return Integer.compare(left, right);
			}
		}
		if (this.prerelease.isEmpty() && other.prerelease.isEmpty()) {
			return 0;
		}
		if (this.prerelease.isEmpty()) {
			return 1;
		}
		if (other.prerelease.isEmpty()) {
			return -1;
		}
		return comparePrerelease(this.prerelease.split("\\."), other.prerelease.split("\\."));
	}

	private static int comparePrerelease(String[] left, String[] right) {
		for (int i = 0; i < Math.min(left.length, right.length); i++) {
			boolean leftNumber = left[i].matches("\\d+");
			boolean rightNumber = right[i].matches("\\d+");
			int compared;
			if (leftNumber && rightNumber) {
				compared = new BigInteger(left[i]).compareTo(new BigInteger(right[i]));
			}
			else if (leftNumber != rightNumber) {
				compared = leftNumber ? -1 : 1;
			}
			else {
				compared = left[i].compareTo(right[i]);
			}
			if (compared != 0) {
				return compared;
			}
		}
		return Integer.compare(left.length, right.length);
	}

}
