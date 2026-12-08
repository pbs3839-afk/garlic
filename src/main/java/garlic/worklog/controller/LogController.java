package garlic.worklog.controller;

import garlic.common.ApiErrors;
import garlic.login.dto.SignedIn;
import garlic.worklog.dto.LogListResponse;
import garlic.worklog.service.LogService;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@ApiErrors.Applies
@RestController
@RequestMapping("/api/projects/{key}/logs")
public class LogController {

	private final LogService service;

	public LogController(LogService service) {
		this.service = service;
	}

	// 작업 기록 목록을 역할과 검색어로 걸러서 준다.
	@GetMapping
	public LogListResponse logs(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@RequestParam(required = false) String role, @RequestParam(required = false) String q,
			@RequestParam(required = false) Integer offset, @RequestParam(required = false) Integer limit) {
		return this.service.logs(me, key, role, q, offset, limit);
	}

}
