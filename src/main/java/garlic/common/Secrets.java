package garlic.common;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 비밀 값처럼 생긴 글자를 찾는다. 팀 저장소에 토큰이나 비밀번호가 들어가지 않게 하려는 것이다.
 *
 * <p>어림으로 잡는 검사다. 환경 변수 이름이나 {@code ${GARLIC_TOKEN}} 같은 자리 표시는 통과시킨다.
 */
public final class Secrets {

	private static final List<Pattern> PATTERNS = List.of(
			// 개인 키 파일의 머리말
			Pattern.compile("-----BEGIN [A-Z ]*PRIVATE KEY-----"),
			// 서비스들이 발급하는 토큰의 머리글자
			Pattern.compile("\\bsk-[A-Za-z0-9_-]{20,}"), Pattern.compile("\\bgh[pousr]_[A-Za-z0-9]{30,}"),
			Pattern.compile("\\bgithub_pat_[A-Za-z0-9_]{30,}"), Pattern.compile("\\bAKIA[0-9A-Z]{16}\\b"),
			Pattern.compile("\\bxox[abprs]-[A-Za-z0-9-]{10,}"),
			// Garlic이 발급한 토큰. 개인 토큰(garlic_m_)과 에이전트 로그인 토큰(garlic_t_, garlic_r_) 모두 이 모양이다.
			Pattern.compile("\\bgarlic_[a-z]_[A-Za-z0-9_-]{20,}"),
			// Authorization 헤더에 값까지 적은 경우
			Pattern.compile("(?i)\\bBearer\\s+[A-Za-z0-9._~+/-]{20,}"));

	/**
	 * password=값, token: 값 처럼 이름과 값을 같이 적은 경우. 값이 12자보다 짧으면 보지 않는다. 이름 앞에는 _ 가 와도 된다.
	 * GARLIC_TOKEN=값 도 잡으려는 것이다. 값이 $, <, { 로 시작하면 넘긴다.
	 */
	private static final Pattern NAMED = Pattern
		.compile("(?i)(?<![A-Za-z0-9])(?:password|passwd|secret|token|api[_-]?key)\\b\\s*[:=]\\s*[\"']?(?![$<{])"
				+ "([A-Za-z0-9._~+/=-]{12,})");

	/**
	 * 값 전체가 자리 표시 모양인지 본다. 값을 -, _, ., /, 대소문자 경계로 나눴을 때 모든 조각이 자리 표시에 흔히 쓰는 낱말이거나
	 * xxxx, **** 같은 되풀이일 때만 자리 표시로 본다. your-token-here는 넘기고, YourCompany2024Secret 처럼 앞만 비슷하고
	 * 다른 글자가 붙은 값은 잡는다.
	 */
	private static final Pattern PLACEHOLDER_WORD = Pattern.compile("(?i)(?:your|my|the|a|an|example|sample|dummy|fake"
			+ "|placeholder|changeme|change|me|please|redacted|replace|with|insert|put|enter|here|goes|token|key|api"
			+ "|secret|password|passwd|pass|access|auth|value|todo|tbd|x+|\\*+)");

	private static final Pattern PLACEHOLDER_SPLIT = Pattern.compile("[-_./+~=]+|(?<=[a-z])(?=[A-Z])");

	private Secrets() {
	}

	static boolean placeholder(String value) {
		boolean any = false;
		for (String part : PLACEHOLDER_SPLIT.split(value)) {
			if (part.isEmpty()) {
				continue;
			}
			if (!PLACEHOLDER_WORD.matcher(part).matches()) {
				return false;
			}
			any = true;
		}
		return any;
	}

	private static boolean namedSecret(String text) {
		Matcher matcher = NAMED.matcher(text);
		while (matcher.find()) {
			if (!placeholder(matcher.group(1))) {
				return true;
			}
		}
		return false;
	}

	public static boolean looksLikeSecret(String... texts) {
		for (String text : texts) {
			if (text == null) {
				continue;
			}
			if (namedSecret(text)) {
				return true;
			}
			for (Pattern pattern : PATTERNS) {
				if (pattern.matcher(text).find()) {
					return true;
				}
			}
		}
		return false;
	}

	/** 비밀 값처럼 보이는 것이 있으면 거절한다. 에이전트가 넣는 글과 사람이 화면에서 넣는 글 모두에 쓴다. */
	public static void checkNoSecrets(String... texts) {
		if (looksLikeSecret(texts)) {
			throw rejection();
		}
	}

	/** 비밀 값이 있을 때 도구가 쓰는 거절. */
	public static Rejection rejection() {
		return new Rejection("비밀 값처럼 보이는 내용이 들어 있어요.", "토큰이나 비밀번호를 빼고 환경 변수 이름만 적어 다시 불러 주세요.");
	}

}
