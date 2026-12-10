package garlic.ops.dto;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 운영 요약. 아침 예약 에이전트(AIOps 2단계)가 읽는다. 수와 코드의 이름만 있고, 로그의 글, 메일, 주소(IP), 프로젝트 키,
 * 사용자가 보낸 값은 없다.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record OpsSummary(@JsonProperty("generated_at") String generatedAt, Server server,
		@JsonProperty("last_24h") Window last24h, @JsonProperty("previous_24h") Window previous24h, List<String> notes) {

	public record Server(@JsonProperty("started_at") String startedAt, @JsonProperty("uptime_hours") double uptimeHours,
			String release, String db, @JsonProperty("heap_used_mb") long heapUsedMb, @JsonProperty("heap_max_mb") long heapMaxMb,
			@JsonProperty("db_pool_active") long dbPoolActive, @JsonProperty("db_pool_pending") long dbPoolPending,
			@JsonProperty("disk_free_gb") double diskFreeGb, @JsonProperty("disk_used_percent") double diskUsedPercent) {
	}

	public record Window(String from, String to, double hours, long requests,
			@JsonProperty("client_errors_4xx") long clientErrors, @JsonProperty("server_errors_5xx") long serverErrors,
			@JsonProperty("slow_over_3s") long slow, @JsonProperty("db_pool_timeouts") long poolTimeouts,
			List<RouteCount> busiest, @JsonProperty("server_errors_by_route") List<RouteCount> serverErrorsByRoute,
			@JsonProperty("slow_by_route") List<RouteCount> slowByRoute, @JsonProperty("log_totals") Map<String, Long> logTotals,
			List<LogCount> logs) {
	}

	public record RouteCount(String route, String status, long count) {
	}

	public record LogCount(String level, String logger, String exception, long count,
			@JsonProperty("last_seen") String lastSeen) {
	}

}
