package garlic.project.controller;

import java.util.List;

import garlic.common.ApiErrors;
import garlic.login.dto.SignedIn;
import garlic.project.dto.KeyCheckResponse;
import garlic.project.dto.ProjectInputRequest;
import garlic.project.dto.ProjectSummaryResponse;
import garlic.project.dto.TemplateResponse;
import garlic.project.service.NewProjectService;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@ApiErrors.Applies
@RestController
public class NewProjectController {

	private final NewProjectService service;

	public NewProjectController(NewProjectService service) {
		this.service = service;
	}

	// 새 프로젝트를 만들 때 고를 틀 목록을 준다.
	@GetMapping("/api/templates")
	public List<TemplateResponse> templates(@RequestAttribute(SignedIn.KEY) SignedIn me) {
		return this.service.templates(me);
	}

	// 프로젝트 키를 쓸 수 있는지 알려 준다.
	@GetMapping("/api/project-keys/{key}")
	public KeyCheckResponse checkKey(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key) {
		return this.service.checkKey(me, key);
	}

	// 새 프로젝트를 만든다.
	@PostMapping("/api/projects")
	public ProjectSummaryResponse create(@RequestAttribute(SignedIn.KEY) SignedIn me,
			@RequestBody ProjectInputRequest input) {
		return this.service.create(me, input);
	}

}
