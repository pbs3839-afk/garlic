package garlic.member.service;

import garlic.common.Inputs;
import garlic.common.Rejection;
import java.text.Normalizer;
import java.util.List;
import java.util.regex.Pattern;

public final class MemberRules {

	public static final int NAME_MAX = 40;

	private static final Pattern NAME = Pattern.compile("^[\\p{L}\\p{N}][\\p{L}\\p{N}._-]*$");

	private static final Pattern PROJECT_KEY = Pattern.compile("^[a-z0-9][a-z0-9_-]{0,39}$");

	private static final List<String> RESERVED = List.of("server", "system");

	private MemberRules() {
	}

	public static String normalize(String name) {
		return (name == null) ? "" : Normalizer.normalize(name, Normalizer.Form.NFC);
	}

	public static void checkName(String name, String param) {
		int length = Inputs.length(name);
		if (length < 1 || length > NAME_MAX) {
			throw new Rejection("이름은 1~" + NAME_MAX + "자예요(지금 " + length + "자).", param + " 값을 줄여 다시 해 주세요.");
		}
		if (!NAME.matcher(name).matches()) {
			throw new Rejection("이름에 쓸 수 없는 글자가 있어요.", param + "에는 글자, 숫자, 점, 밑줄, 붙임표만 쓰고 글자나 숫자로 시작해 주세요.");
		}
		if (RESERVED.contains(name.toLowerCase())) {
			throw new Rejection("서버가 쓰는 이름이에요(" + name + ").", param + "에 다른 이름을 적어 주세요.");
		}
	}

	public static void checkProjectKey(String key, String param) {
		if (key == null || !PROJECT_KEY.matcher(key).matches()) {
			throw new Rejection("프로젝트 키가 형식에 맞지 않아요.", param + "에는 영어 소문자, 숫자, -, _ 를 40자까지 쓰고 글자나 숫자로 시작해 주세요.");
		}
	}

}
