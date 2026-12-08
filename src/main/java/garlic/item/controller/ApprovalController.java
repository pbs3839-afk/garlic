package garlic.item.controller;

import garlic.common.ApiErrors;
import garlic.item.dto.ReviewApproveRequest;
import garlic.item.dto.ReviewApproveResponse;
import garlic.item.dto.ReviewEditRequest;
import garlic.item.dto.ReviewItemResponse;
import garlic.item.dto.ReviewListResponse;
import garlic.item.dto.ReviewRejectResponse;
import garlic.item.dto.ReviewStampRequest;
import garlic.item.service.ApprovalService;
import garlic.login.dto.SignedIn;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@ApiErrors.Applies
@RestController
@RequestMapping("/api/projects/{key}")
public class ApprovalController {

	private final ApprovalService service;

	public ApprovalController(ApprovalService service) {
		this.service = service;
	}

	// 승인을 기다리는 항목 목록을 준다.
	@GetMapping("/reviews")
	public ReviewListResponse reviews(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key) {
		return this.service.reviews(me, key);
	}

	// 검토 중인 항목을 승인한다.
	@PostMapping("/items/{id}/approve")
	public ReviewApproveResponse approve(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@PathVariable long id, @RequestBody ReviewApproveRequest request) {
		return this.service.approve(me, key, id, request);
	}

	// 검토 중인 항목을 거절한다.
	@PostMapping("/items/{id}/reject")
	public ReviewRejectResponse reject(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@PathVariable long id, @RequestBody ReviewStampRequest stamp) {
		return this.service.reject(me, key, id, stamp);
	}

	// 검토 중인 항목의 내용을 승인 전에 고친다.
	@PatchMapping("/items/{id}")
	public ReviewItemResponse edit(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@PathVariable long id, @RequestBody ReviewEditRequest edit) {
		return this.service.edit(me, key, id, edit);
	}

}
