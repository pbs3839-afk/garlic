package garlic.settingwatch.service;

/** setting_watches.outcome 에 적는 값. 화면과 도구는 newer 만 보여 준다. */
public final class WatchOutcome {

	public static final String PENDING = "pending";

	public static final String CURRENT = "current";

	public static final String NEWER = "newer";

	public static final String UNKNOWN = "unknown";

	public static final String FAILED = "failed";

	public static final String IGNORED = "ignored";

	public static final String FAILED_DETAIL = "GitHub에서 읽지 못했다.";

	private WatchOutcome() {
	}

}
