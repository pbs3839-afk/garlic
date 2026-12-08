package garlic.settingwatch.controller;

import garlic.common.ApiErrors;
import garlic.login.dto.SignedIn;
import garlic.settingwatch.dto.SettingVersionsResponse;
import garlic.settingwatch.service.SettingWatch;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@ApiErrors.Applies
@RestController
@RequestMapping("/api/projects/{key}/setting-versions")
public class SettingVersionController {

	private final SettingWatch watch;

	public SettingVersionController(SettingWatch watch) {
		this.watch = watch;
	}

	// 더 새 버전이 있는 승인된 세팅을 준다.
	@GetMapping
	public SettingVersionsResponse versions(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key) {
		return this.watch.versions(me, key);
	}

}
