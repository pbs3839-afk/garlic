package garlic.project.controller;

import garlic.common.ApiError;
import garlic.common.ApiErrors;
import garlic.login.dto.SignedIn;
import garlic.project.dto.OverviewResponse;
import garlic.project.dto.ProjectCloseRequest;
import garlic.project.dto.ProjectDetailResponse;
import garlic.project.dto.ProjectSummaryResponse;
import garlic.project.service.ProjectCloseService;
import garlic.project.service.ProjectService;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@ApiErrors.Applies
@RestController
@RequestMapping("/api/projects/{key}")
public class ProjectController {

	private final ProjectService service;

	private final ProjectCloseService closing;

	public ProjectController(ProjectService service, ProjectCloseService closing) {
		this.service = service;
		this.closing = closing;
	}

	// 프로젝트 정보와 설정을 준다.
	@GetMapping
	public ProjectDetailResponse project(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key) {
		return this.service.project(me, key);
	}

	// 프로젝트 첫 화면의 요약을 준다.
	@GetMapping("/overview")
	public OverviewResponse overview(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key) {
		return this.service.overview(me, key);
	}

	// 주인이 키를 다시 적어 프로젝트를 닫는다. 닫힌 프로젝트는 팀원과 에이전트에게 없는 프로젝트로 보인다.
	@PostMapping("/close")
	public ResponseEntity<Void> close(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@RequestBody ProjectCloseRequest request) {
		this.closing.close(me, key, request);
		return ResponseEntity.noContent().build();
	}

	// 주인이 닫은 지 30일 안의 프로젝트를 되살린다.
	@PostMapping("/reopen")
	public ProjectSummaryResponse reopen(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key) {
		return this.closing.reopen(me, key);
	}

	// 없는 /api 주소에 404를 준다.
	@RequestMapping("/**")
	public void unknown() {
		throw ApiError.notFound("없는 주소예요. 화면과 서버의 버전이 맞는지 확인해 주세요.");
	}

}
