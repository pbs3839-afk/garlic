package garlic.ops.service;

import java.util.Map;

/**
 * 한 시점의 누적 값. 두 시점을 빼면 그 사이에 일어난 일이 된다.
 *
 * @param at 잰 때(밀리초)
 * @param requests 요청 수. 키는 (방법, 주소 모양, 응답 코드)다. 주소 모양은 /p/{project}/mcp 처럼 프로젝트 키가 빠진 것이다.
 * @param slow 3초 넘게 걸린 요청 수. 키는 requests와 같다. 오래 열어 두는 MCP 연결(GET)은 세지 않는다.
 * @param logs 서버 로그의 경고와 오류 수
 * @param poolTimeouts DB 연결을 기다리다 못 받은 수
 */
public record OpsSnapshot(long at, Map<Request, Long> requests, Map<Request, Long> slow,
		Map<OpsLogCounter.Kind, Long> logs, long poolTimeouts) {

	public record Request(String method, String uri, String status) {
	}

}
