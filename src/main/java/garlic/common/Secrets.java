package garlic.common;

import java.util.List;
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
			Pattern.compile("(?i)\\bBearer\\s+[A-Za-z0-9._~+/-]{20,}"),
			// password=값, token: 값 처럼 이름과 값을 같이 적은 경우. 값이 12자보다 짧으면 보지 않는다.
			// 이름 앞에는 _ 가 와도 된다. GARLIC_TOKEN=값 도 잡으려는 것이다.
			// 값이 $, <, { 로 시작하거나 your-token-here, xxxxxxxx, example, changeme 같은 흔한 자리 표시로 시작하면 넘긴다.
			Pattern.compile("(?i)(?<![A-Za-z0-9])(password|passwd|secret|token|api[_-]?key)\\b\\s*[:=]\\s*[\"']?(?![$<{])"
					+ "(?!(?:your|example|sample|dummy|fake|placeholder|changeme|redacted|replace|x{4}))"
					+ "[A-Za-z0-9._~+/=-]{12,}"));

	private Secrets() {
	}

	public static boolean looksLikeSecret(String... texts) {
		for (String text : texts) {
			if (text == null) {
				continue;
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
			throw new Rejection("비밀 값처럼 보이는 내용이 들어 있어요.", "토큰이나 비밀번호를 빼고 환경 변수 이름만 적어 다시 불러 주세요.");
		}
	}

}
