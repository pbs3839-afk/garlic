package garlic.claim.controller;

import garlic.claim.dto.ClaimListResponse;
import garlic.claim.dto.ClaimReleaseResponse;
import garlic.claim.service.ClaimService;
import garlic.common.ApiErrors;
import garlic.login.dto.SignedIn;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@ApiErrors.Applies
@RestController
@RequestMapping("/api/projects/{key}/claims")
public class ClaimController {

	private final ClaimService service;

	public ClaimController(ClaimService service) {
		this.service = service;
	}

	// 프로젝트의 작업 중 표시 목록을 준다.
	@GetMapping
	public ClaimListResponse claims(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key) {
		return this.service.claims(me, key);
	}

	// 작업 중 표시 하나를 사람이 화면에서 푼다.
	@PostMapping("/{id}/release")
	public ClaimReleaseResponse release(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@PathVariable long id) {
		return this.service.release(me, key, id);
	}

}
