package garlic.common.github;

/** 한 저장소를 읽지 못함. 상태 코드만 적고 응답 본문은 넣지 않는다. */
public class GithubFailure extends RuntimeException {

	private final int status;

	public GithubFailure(int status) {
		super("GitHub에서 읽지 못했다(" + status + ").");
		this.status = status;
	}

	public boolean temporary() {
		return this.status == 0 || this.status >= 500;
	}

	/** 서버의 GitHub 토큰이 거절됐다(401). 저장소 탓이 아니라서 다른 저장소도 똑같이 실패한다. */
	public boolean unauthorized() {
		return this.status == 401;
	}

}
