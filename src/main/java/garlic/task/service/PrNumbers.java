package garlic.task.service;

import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class PrNumbers {

	private static final Pattern URL = Pattern.compile("https?://\\S+");

	private static final Pattern PULL = Pattern.compile("^https?://github\\.com/([^/\\s]+/[^/\\s]+)/pull/(\\d{1,9})(?!\\d)");

	private static final Pattern NUMBER = Pattern.compile("(?<![\\p{L}\\p{N}_./-])#?(\\d{1,9})(?![\\p{L}\\p{N}_./-])");

	private PrNumbers() {
	}

	static Set<Long> of(String text, String repo) {
		Set<Long> numbers = new TreeSet<>();
		if (text == null || text.isBlank()) {
			return numbers;
		}
		Matcher url = URL.matcher(text);
		StringBuilder rest = new StringBuilder();
		while (url.find()) {
			Matcher pull = PULL.matcher(url.group());
			if (pull.find() && pull.group(1).equalsIgnoreCase(repo)) {
				numbers.add(Long.parseLong(pull.group(2)));
			}
			url.appendReplacement(rest, " ");
		}
		url.appendTail(rest);
		Matcher number = NUMBER.matcher(rest);
		while (number.find()) {
			numbers.add(Long.parseLong(number.group(1)));
		}
		return numbers;
	}

}
