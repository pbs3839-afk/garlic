package garlic.ops.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import garlic.ops.dto.OpsSummary;
import org.junit.jupiter.api.Test;

class OpsSummaryServiceTest {

	private static final OpsSnapshot.Request MCP = new OpsSnapshot.Request("POST", "/p/{project}/mcp", "200");

	private static final OpsSnapshot.Request MCP_500 = new OpsSnapshot.Request("POST", "/p/{project}/mcp", "500");

	private static final OpsSnapshot.Request LOGIN_401 = new OpsSnapshot.Request("GET", "/api/me", "401");

	private static final OpsLogCounter.Kind DB_ERROR = new OpsLogCounter.Kind("ERROR", "ClaimCheckController",
			"SQLTransientConnectionException");

	private static final long HOUR = 3_600_000L;

	@Test
	void 두_시점을_빼서_그_사이의_요청과_오류를_센다() {
		OpsSnapshot from = new OpsSnapshot(0, Map.of(MCP, 100L, MCP_500, 1L), Map.of(), Map.of(DB_ERROR, 2L), 1);
		OpsSnapshot to = new OpsSnapshot(24 * HOUR, Map.of(MCP, 400L, MCP_500, 4L, LOGIN_401, 7L), Map.of(MCP, 5L),
				Map.of(DB_ERROR, 5L), 3);

		OpsSummary.Window window = OpsSummaryService.window(from, to, Map.of(DB_ERROR, new OpsLogCounter.Seen(5, 0, 20 * HOUR)));

		assertThat(window.hours()).isEqualTo(24.0);
		assertThat(window.requests()).isEqualTo(310);
		assertThat(window.serverErrors()).isEqualTo(3);
		assertThat(window.clientErrors()).isEqualTo(7);
		assertThat(window.slow()).isEqualTo(5);
		assertThat(window.poolTimeouts()).isEqualTo(2);
		assertThat(window.busiest().get(0)).isEqualTo(new OpsSummary.RouteCount("POST /p/{project}/mcp", null, 303));
		assertThat(window.serverErrorsByRoute()).containsExactly(new OpsSummary.RouteCount("POST /p/{project}/mcp", "500", 3));
		assertThat(window.logTotals()).containsEntry("ERROR", 3L).containsEntry("WARN", 0L);
		assertThat(window.logs()).singleElement().satisfies(log -> {
			assertThat(log.count()).isEqualTo(3);
			assertThat(log.exception()).isEqualTo("SQLTransientConnectionException");
			assertThat(log.lastSeen()).isEqualTo("1970-01-02T05:00:00+09:00");
		});
	}

	@Test
	void 비교할_시점은_그_때나_그_전에_남긴_것_가운데_가장_늦은_것이다() {
		OpsSnapshot a = new OpsSnapshot(0, Map.of(), Map.of(), Map.of(), 0);
		OpsSnapshot b = new OpsSnapshot(HOUR, Map.of(), Map.of(), Map.of(), 0);
		OpsSnapshot c = new OpsSnapshot(2 * HOUR, Map.of(), Map.of(), Map.of(), 0);

		assertThat(OpsSummaryService.before(List.of(a, b, c), HOUR + 1)).isSameAs(b);
		assertThat(OpsSummaryService.before(List.of(a, b, c), -1)).isNull();
	}

	@Test
	void MCP의_오래_열린_GET_연결만_느린_요청에서_뺀다() {
		assertThat(OpsSnapshots.streaming(new OpsSnapshot.Request("GET", "/p/{project}/mcp", "200"))).isTrue();
		assertThat(OpsSnapshots.streaming(MCP)).isFalse();
	}

}
