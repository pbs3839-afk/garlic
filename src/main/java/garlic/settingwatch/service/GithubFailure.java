package garlic.settingwatch.service;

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

}
