package garlic.settingchoice.controller;

import garlic.common.ApiErrors;
import garlic.login.dto.SignedIn;
import garlic.settingchoice.dto.SettingChoicesResponse;
import garlic.settingchoice.dto.SettingGroupRequest;
import garlic.settingchoice.dto.SettingPickRequest;
import garlic.settingchoice.dto.SettingUseRequest;
import garlic.settingchoice.service.SettingChoiceService;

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
@RequestMapping("/api/projects/{key}/setting-choices")
public class SettingChoiceController {

	private final SettingChoiceService service;

	public SettingChoiceController(SettingChoiceService service) {
		this.service = service;
	}

	// 세팅의 쓰임(필수, 선택), 묶음, 내가 고른 것을 준다. 승인자에게는 누가 무엇을 골랐는지도 준다.
	@GetMapping
	public SettingChoicesResponse choices(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key) {
		return this.service.choices(me, key);
	}

	// 내가 쓸 선택 세팅을 고르거나 푼다.
	@PostMapping("/items/{id}/pick")
	public SettingChoicesResponse pick(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@PathVariable long id, @RequestBody SettingPickRequest request) {
		return this.service.pick(me, key, id, request == null ? null : request.picked());
	}

	// 승인된 세팅을 필수나 선택으로 바꾸고, 선택이면 묶음을 정한다.
	@PostMapping("/items/{id}/use")
	public SettingChoicesResponse use(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@PathVariable long id, @RequestBody SettingUseRequest request) {
		return this.service.setUse(me, key, id, request);
	}

	// 선택 세팅 묶음을 만든다.
	@PostMapping("/groups")
	public SettingChoicesResponse createGroup(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@RequestBody SettingGroupRequest request) {
		return this.service.createGroup(me, key, request);
	}

	// 묶음의 이름이나 고르는 규칙을 바꾼다.
	@PatchMapping("/groups/{id}")
	public SettingChoicesResponse updateGroup(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@PathVariable long id, @RequestBody SettingGroupRequest request) {
		return this.service.updateGroup(me, key, id, request);
	}

}
