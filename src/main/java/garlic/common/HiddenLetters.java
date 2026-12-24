package garlic.common;

import java.util.regex.Pattern;

/**
 * 화면에 보이지 않는 글자를 지운다. 사람이 읽고 승인한 글과 에이전트가 받는 글이 같게 하려는 것이다.
 *
 * <p>거절하지 않고 지운다. 웹에서 복사한 글에는 폭 없는 빈칸이 흔히 섞여 있고, 적은 사람도 그것을 볼 수 없다.
 */
public final class HiddenLetters {

	private static final String EMOJI = "\\x{A9}\\x{AE}\\x{203C}\\x{2049}\\x{2122}\\x{2139}\\x{2190}-\\x{2BFF}\\x{3030}"
			+ "\\x{303D}\\x{3297}\\x{3299}\\x{1F000}-\\x{1FAFF}";

	/**
	 * 앞의 묶음은 남기고 뒤의 것은 지운다. 앞의 묶음은 이모지다. 잉글랜드·스코틀랜드·웨일스 깃발의 태그 글자, 그림 모양을 고르는
	 * 글자(U+FE0E, U+FE0F), 두 이모지를 하나로 잇는 글자(U+200D)는 이모지에 붙어 있을 때만 남긴다. 지우는 것은 줄바꿈과 탭이 아닌
	 * 제어 문자, 형식 글자, 결합 막이, 변형 선택자, 한글 채움 문자, 태그 글자다.
	 */
	private static final Pattern HIDDEN = Pattern.compile("(\\x{1F3F4}\\x{E0067}\\x{E0062}"
			+ "(?:\\x{E0065}\\x{E006E}\\x{E0067}|\\x{E0073}\\x{E0063}\\x{E0074}|\\x{E0077}\\x{E006C}\\x{E0073})\\x{E007F}"
			+ "|[" + EMOJI + "][\\x{FE0E}\\x{FE0F}]?(?:\\x{200D}(?=[" + EMOJI + "]))?|[0-9#*]\\x{FE0F}(?=\\x{20E3}))"
			+ "|[\\p{Cc}\\p{Cf}&&[^\\t\\n\\r]]|[\\x{34F}\\x{115F}\\x{1160}\\x{17B4}\\x{17B5}\\x{180B}-\\x{180F}\\x{2065}\\x{3164}"
			+ "\\x{FE00}-\\x{FE0F}\\x{FFA0}\\x{FFF0}-\\x{FFF8}\\x{E0000}-\\x{E0FFF}]");

	/** 줄 나눔과 문단 나눔 글자. 지우면 앞뒤 낱말이 붙어서 보통 줄바꿈으로 바꾼다. */
	private static final Pattern SEPARATORS = Pattern.compile("[\\x{2028}\\x{2029}]");

	private HiddenLetters() {
	}

	/** 꼭 있어야 하는 글. 보이지 않는 글자를 지우고 {@link Inputs#text}처럼 다듬는다. */
	public static String text(String value) {
		return Inputs.text(remove(value));
	}

	/** 없어도 되는 글. 보이지 않는 글자를 지우고 {@link Inputs#optional}처럼 다듬는다. */
	public static String optional(String value) {
		return Inputs.optional(remove(value));
	}

	private static String remove(String value) {
		return (value == null) ? null : HIDDEN.matcher(SEPARATORS.matcher(value).replaceAll("\n")).replaceAll("$1");
	}

}
