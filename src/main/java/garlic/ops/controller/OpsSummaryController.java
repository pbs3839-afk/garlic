package garlic.ops.controller;

import java.util.Map;

import garlic.auth.Caller;
import garlic.ops.dto.OpsSummary;
import garlic.ops.service.OpsAdmins;
import garlic.ops.service.OpsSummaryService;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

/**
 * 서버 운영 요약(AIOps 2단계). 아침 예약 에이전트가 에이전트 토큰으로 부른다.
 *
 * <p>서버를 맡은 사람(GARLIC_OPS_ADMINS에 적은 프로젝트/이름)의 토큰만 받는다. 그 밖의 사람에게는 주소가 없는 것처럼 404를 준다.
 * MCP 도구로 만들지 않은 것은 모든 에이전트의 도구 목록에 실리지 않게 하려는 것이다.
 */
@RestController
public class OpsSummaryController {

	private final OpsSummaryService service;

	private final OpsAdmins admins;

	public OpsSummaryController(OpsSummaryService service, OpsAdmins admins) {
		this.service = service;
		this.admins = admins;
	}

	// 서버를 맡은 사람의 에이전트에게 가린 운영 요약을 준다.
	@GetMapping("/p/{project}/ops/summary")
	public ResponseEntity<?> summary(@PathVariable String project, @RequestAttribute(Caller.KEY) Caller caller) {
		if (!this.admins.allows(caller)) {
			return ResponseEntity.status(HttpStatus.NOT_FOUND)
				.body(Map.of("error", "not_found", "message", "없는 주소예요."));
		}
		OpsSummary summary = this.service.summary();
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(summary);
	}

}
