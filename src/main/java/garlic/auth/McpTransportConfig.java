package garlic.auth;

import java.util.Map;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.ai.mcp.server.common.autoconfigure.properties.McpServerStreamableHttpProperties;
import org.springframework.ai.mcp.server.webmvc.transport.WebMvcStreamableServerTransportProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring AI가 기본으로 만드는 MCP 전송 계층을 대신한다.
 *
 * <p>기본 것과 다른 점은 하나다. TokenFilter가 요청에 붙인 Caller를 도구가 꺼낼 수 있게 넘긴다.
 * Caller가 없는 요청은 여기서 예외로 끝나서, 토큰 확인을 거치지 않고는 도구에 닿지 못한다.
 *
 * <p>나머지 설정은 기본 것처럼 properties에서 옮긴다. 세션 한도와 유휴 시간을 빼면 builder의 기본값
 * (10만 개, 정리 안 함)이 되어 세션이 서버를 다시 켤 때까지 쌓인다(CVE-2026-59490).
 */
@Configuration
public class McpTransportConfig {

	@Bean
	WebMvcStreamableServerTransportProvider webMvcStreamableServerTransportProvider(
			@Qualifier("mcpServerJsonMapper") JsonMapper jsonMapper, McpServerStreamableHttpProperties properties) {
		return WebMvcStreamableServerTransportProvider.builder()
			.jsonMapper(new JacksonMcpJsonMapper(jsonMapper))
			.mcpEndpoint(properties.getMcpEndpoint())
			.keepAliveInterval(properties.getKeepAliveInterval())
			.maxSessions(properties.getMaxSessions())
			.sessionIdleTimeout(properties.getSessionIdleTimeout())
			.disallowDelete(properties.isDisallowDelete())
			.contextExtractor(request -> {
				Object caller = request.attribute(Caller.KEY)
					.orElseThrow(() -> new IllegalStateException("토큰 확인을 거치지 않은 요청이다."));
				return McpTransportContext.create(Map.of(Caller.KEY, caller));
			})
			.build();
	}

}
