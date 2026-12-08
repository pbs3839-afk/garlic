package garlic.common;

/**
 * 도구가 입력을 받지 않을 때 던진다. 이유와 고치는 방법을 한 문장씩 담는다.
 *
 * <p>에이전트는 이 두 문장을 읽고 스스로 고쳐서 다시 부른다.
 */
public class Rejection extends RuntimeException {

	private final String reason;

	private final String fix;

	public Rejection(String reason, String fix) {
		super("거절: " + reason + " " + fix);
		this.reason = reason;
		this.fix = fix;
	}

	public String reason() {
		return this.reason;
	}

	public String fix() {
		return this.fix;
	}

}
