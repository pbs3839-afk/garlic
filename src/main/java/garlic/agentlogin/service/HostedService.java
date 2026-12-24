package garlic.agentlogin.service;

import java.util.Arrays;
import java.util.Optional;

public enum HostedService {

	CLAUDE("claude", "Claude", "claude.ai 설정의 커넥터"),

	CURSOR("cursor", "Cursor", "cursor.com/agents");

	private final String key;

	private final String label;

	private final String place;

	HostedService(String key, String label, String place) {
		this.key = key;
		this.label = label;
		this.place = place;
	}

	public String key() {
		return this.key;
	}

	public String label() {
		return this.label;
	}

	public String place() {
		return this.place;
	}

	/** 키(claude, cursor)로 찾는다. */
	public static Optional<HostedService> ofKey(String key) {
		return Arrays.stream(values()).filter(service -> service.key.equals(key)).findFirst();
	}

	/** 돌아갈 주소로 찾는다. 이 컴퓨터로 돌아가는 프로그램이면 빈 값이다. */
	public static Optional<HostedService> ofRedirect(String uri) {
		return Optional.ofNullable(uri).map(OAuthRules.HOSTED_REDIRECTS::get);
	}

}
