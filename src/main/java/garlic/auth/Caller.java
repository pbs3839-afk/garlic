package garlic.auth;

import io.modelcontextprotocol.common.McpTransportContext;

/**
 * 도구를 부른 사람과 프로젝트. 토큰과 주소에서 서버가 정한 값이고, 에이전트가 넘긴 값이 아니다.
 */
public record Caller(String member, String project) {

	/** TokenFilter가 요청에 붙이고, MCP 전송 계층이 도구까지 넘길 때 쓰는 이름. */
	public static final String KEY = "garlic.caller";

	public static Caller from(McpTransportContext context) {
		if (context.get(KEY) instanceof Caller caller) {
			return caller;
		}
		throw new IllegalStateException("호출한 사람을 알 수 없다. 토큰 확인을 거치지 않은 요청이다.");
	}

}
