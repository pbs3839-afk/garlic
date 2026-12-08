package garlic.project.controller;

import java.util.List;

import garlic.common.ApiErrors;
import garlic.login.dto.SignedIn;
import garlic.project.dto.ProjectChangeResponse;
import garlic.project.dto.ProjectDetailResponse;
import garlic.project.dto.ProjectEditRequest;
import garlic.project.service.ProjectSettingsService;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@ApiErrors.Applies
@RestController
@RequestMapping("/api/projects/{key}")
public class ProjectSettingsController {

	private final ProjectSettingsService service;

	public ProjectSettingsController(ProjectSettingsService service) {
		this.service = service;
	}

	// 프로젝트 설정(이름, 역할, 항목 종류)을 저장한다.
	@PatchMapping
	public ProjectDetailResponse save(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@RequestBody ProjectEditRequest request) {
		return this.service.save(me, key, request);
	}

	// 프로젝트 설정의 변경 이력을 준다.
	@GetMapping("/history")
	public List<ProjectChangeResponse> history(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key) {
		return this.service.history(me, key);
	}

}
