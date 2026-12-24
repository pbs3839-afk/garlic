package garlic.common;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 들어온 값을 다듬는 방법을 한곳에 둔다. 도구와 승인 API가 같은 방법으로 다듬는다.
 */
public final class Inputs {

	// 줄을 바꾸는 글자(\R)와 그 밖의 제어 문자. 이어진 것은 하나로 본다
	private static final Pattern BREAKS = Pattern.compile("(?:\\R|\\p{Cntrl})+");

	// 줄바꿈과 다음 줄의 들여쓰기
	private static final Pattern NEXT_LINE = Pattern.compile(BREAKS.pattern() + "[ \\t]*");

	private Inputs() {
	}

	/** 꼭 있어야 하는 글. 앞뒤 빈칸을 떼고, 없으면 빈 글로 본다. 비었는지는 길이 검사가 본다. */
	public static String text(String value) {
		return (value == null) ? "" : value.trim();
	}

	/** 없어도 되는 글. 앞뒤 빈칸을 떼고, 비었으면 없는 것으로 본다. */
	public static String optional(String value) {
		return (value == null || value.isBlank()) ? null : value.trim();
	}

	/**
	 * 팀원이나 에이전트가 적은 글을 한 줄로 만든다. 도구의 답에 넣을 때 쓴다. 줄바꿈이 남으면 적은 글이 서버가 쓴 구역이나
	 * 안내처럼 보일 수 있다.
	 */
	public static String oneLine(String value) {
		return (value == null) ? null : BREAKS.matcher(value).replaceAll(" ");
	}

	/** 여러 줄 글의 둘째 줄부터 앞에 인용 표시를 붙인다. 적은 글이 새 구역의 제목으로 보이지 않게 한다. */
	public static String quoted(String value) {
		return NEXT_LINE.matcher(value).replaceAll("\n  | ");
	}

	/** 번호 목록에서 빈 것과 겹치는 것을 뺀다. 순서는 그대로 둔다. */
	public static List<Long> ids(List<Long> values) {
		LinkedHashSet<Long> result = new LinkedHashSet<>();
		if (values != null) {
			for (Long value : values) {
				if (value != null) {
					result.add(value);
				}
			}
		}
		return new ArrayList<>(result);
	}

	/**
	 * 역할 목록을 확인한다. 빈 것과 겹치는 것을 빼고, 하나도 없거나 이 프로젝트에 없는 역할이 있으면 거절한다.
	 * @param param 고치는 방법에 적을 입력값 이름
	 */
	public static List<String> roles(List<String> given, List<String> known, String param) {
		LinkedHashSet<String> roles = new LinkedHashSet<>();
		if (given != null) {
			for (String role : given) {
				if (role != null && !role.isBlank()) {
					roles.add(role.trim());
				}
			}
		}
		String fix = param + "에 다음 중에서 적어 주세요: " + String.join(", ", known) + ".";
		if (roles.isEmpty()) {
			throw new Rejection("역할이 하나 이상 필요해요.", fix);
		}
		for (String role : roles) {
			requireRole(role, known, param);
		}
		return new ArrayList<>(roles);
	}

	/** 이 프로젝트에 없는 종류를 적었을 때의 거절. */
	public static Rejection unknownKind(String kind, List<String> known, String param) {
		return new Rejection("이 프로젝트에 없는 종류예요(" + kind + ").",
				param + "에 다음 중에서 적어 주세요: " + String.join(", ", known) + ".");
	}

	/** 역할 하나가 이 프로젝트에 있는지 확인한다. */
	public static void requireRole(String role, List<String> known, String param) {
		if (!known.contains(role)) {
			throw unknownRole(role, known, param);
		}
	}

	/** 이 프로젝트에 없는 역할을 적었을 때의 거절. */
	public static Rejection unknownRole(String role, List<String> known, String param) {
		return new Rejection("이 프로젝트에 없는 역할이에요(" + role + ").",
				param + "에 다음 중에서 적어 주세요: " + String.join(", ", known) + ".");
	}

	/** 글자 수. MySQL의 CHAR_LENGTH()와 같게 센다. */
	public static int length(String text) {
		return text.codePointCount(0, text.length());
	}

}
