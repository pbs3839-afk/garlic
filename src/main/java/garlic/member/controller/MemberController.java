package garlic.member.controller;

import java.util.List;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;

import garlic.common.ApiErrors;
import garlic.login.config.LoginSettings;
import garlic.login.dto.SignedIn;
import garlic.member.dto.InvitedResponse;
import garlic.member.dto.NewInviteRequest;
import garlic.member.dto.OwnerChangeRequest;
import garlic.member.dto.PersonResponse;
import garlic.member.dto.RoleChangeRequest;
import garlic.member.service.MemberService;
import garlic.project.dto.ProjectSummaryResponse;

import org.springframework.http.ResponseEntity;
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
public class MemberController {

	private final MemberService service;

	private final LoginSettings settings;

	public MemberController(MemberService service, LoginSettings settings) {
		this.service = service;
		this.settings = settings;
	}

	// 프로젝트의 사람과 초대, 각자의 에이전트 토큰 목록을 준다.
	@GetMapping("/people")
	public List<PersonResponse> people(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key) {
		return this.service.people(me, key);
	}

	// 사람을 프로젝트에 초대하고 초대 링크를 만든다.
	@PostMapping("/invites")
	public InvitedResponse invite(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@RequestBody NewInviteRequest request, HttpServletRequest http) {
		return this.service.invite(me, key, request, this.settings.origin(http) + InviteLinkController.PATH);
	}

	// 보낸 초대를 취소한다.
	@PostMapping("/invites/{id}/cancel")
	public Map<String, Object> cancel(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@PathVariable long id) {
		return this.service.cancel(me, key, id);
	}

	// 팀원의 역할을 바꾼다.
	@PatchMapping("/people/{id}")
	public PersonResponse changeRole(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@PathVariable long id, @RequestBody RoleChangeRequest request) {
		return this.service.changeRole(me, key, id, request);
	}

	// 팀원을 프로젝트에서 내보내고 그 사람의 에이전트 연결을 끊는다.
	@PostMapping("/people/{id}/remove")
	public ResponseEntity<Void> remove(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@PathVariable long id) {
		this.service.remove(me, key, id);
		return ResponseEntity.noContent().build();
	}

	// 프로젝트 주인을 다른 사람에게 넘긴다.
	@PostMapping("/owner")
	public ProjectSummaryResponse transfer(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@RequestBody OwnerChangeRequest request) {
		return this.service.transfer(me, key, request);
	}

}
