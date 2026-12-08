package garlic.settingwatch.service;

/** GitHub 호출 한도. 메시지는 고정이다. 토큰과 응답 본문은 넣지 않는다. */
public class GithubRateLimit extends RuntimeException {

	public GithubRateLimit() {
		super("GitHub 호출 한도에 걸렸다.");
	}

}
