package garlic.agentlogin.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;

import garlic.agentlogin.dto.PendingRequestDto;

class PendingRequestsTest {

	private static final Clock CLOCK = Clock.fixed(Instant.ofEpochMilli(1_000_000L), ZoneId.of("UTC"));

	private static PendingRequestDto request(String source, String clientId, String redirect) {
		long now = CLOCK.millis();
		return new PendingRequestDto(source, "browser", clientId, "프로그램", redirect, "state", "challenge", "game", "mcp", now,
				now + PendingRequests.life());
	}

	@Test
	void 한_프로그램의_동의_전_요청은_20개까지이고_여러_사람이_같이_쓰는_프로그램은_세지_않는다() {
		PendingRequests pending = new PendingRequests(CLOCK);
		for (int i = 0; i < 20; i++) {
			assertThat(pending.put("local-" + i, request("198.51.100." + i, "client-local-0000000000", "http://localhost:1/cb")))
				.isTrue();
		}
		assertThat(pending.put("local-x", request("198.51.100.99", "client-local-0000000000", "http://localhost:1/cb"))).isFalse();

		String cimd = CimdClients.internalId("https://claude.ai/oauth/claude-code-client-metadata");
		for (int i = 0; i < 21; i++) {
			assertThat(pending.put("cimd-" + i, request("203.0.113." + i, cimd, "http://localhost:1/cb"))).isTrue();
			assertThat(pending.put("cursor-" + i,
					request("192.0.2." + i, "client-cursor-000000000", "https://www.cursor.com/agents/mcp/oauth/callback")))
				.isTrue();
		}

		for (int i = 0; i < 20; i++) {
			pending.put("same-" + i, request("203.0.113.200", cimd, "http://localhost:1/cb"));
		}
		assertThat(pending.put("same-x", request("203.0.113.200", cimd, "http://localhost:1/cb"))).isFalse();
	}

}
