package garlic.webhook.controller;

import jakarta.servlet.http.HttpServletRequest;

import garlic.common.ApiErrors;
import garlic.login.config.LoginSettings;
import garlic.login.dto.SignedIn;
import garlic.webhook.dto.GithubWebhookResponse;
import garlic.webhook.service.GithubWebhookSettings;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@ApiErrors.Applies
@RestController
@RequestMapping("/api/projects/{key}/github-webhook")
public class GithubWebhookSettingsController {

	private final GithubWebhookSettings service;

	private final LoginSettings settings;

	public GithubWebhookSettingsController(GithubWebhookSettings service, LoginSettings settings) {
		this.service = service;
		this.settings = settings;
	}

	// 웹훅 주소와 비밀값을 준다. 주인만 본다.
	@GetMapping
	public GithubWebhookResponse show(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			HttpServletRequest request) {
		return this.service.show(me, key, this.settings.origin(request));
	}

	// 비밀값을 새로 만들어 웹훅을 켠다.
	@PostMapping
	public GithubWebhookResponse renew(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			HttpServletRequest request) {
		return this.service.renew(me, key, this.settings.origin(request));
	}

	// 비밀값을 지워 웹훅을 끈다.
	@PostMapping("/off")
	public GithubWebhookResponse off(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			HttpServletRequest request) {
		return this.service.off(me, key, this.settings.origin(request));
	}

}
