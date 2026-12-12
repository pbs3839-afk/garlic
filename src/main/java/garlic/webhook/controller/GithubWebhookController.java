package garlic.webhook.controller;

import garlic.webhook.service.GithubWebhookService;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 저장소 설정의 GitHub 웹훅이 부르는 주소. 토큰 대신 프로젝트의 비밀값으로 만든 서명으로 확인한다.
 * 비밀값이 없는 프로젝트(웹훅을 켜지 않았거나 없는 프로젝트)는 404, 서명이 틀리면 401, 맞으면 204다.
 */
@RestController
@RequestMapping("/hooks/github")
public class GithubWebhookController {

	private final GithubWebhookService service;

	public GithubWebhookController(GithubWebhookService service) {
		this.service = service;
	}

	// GitHub이 보낸 이벤트를 서명으로 확인하고 받는다
	@PostMapping("/{project}")
	public ResponseEntity<Void> receive(@PathVariable String project,
			@RequestHeader(value = "X-GitHub-Event", required = false) String event,
			@RequestHeader(value = "X-Hub-Signature-256", required = false) String signature,
			@RequestBody(required = false) byte[] body) {
		return switch (this.service.receive(project, event, signature, body)) {
			case UNKNOWN -> ResponseEntity.status(HttpStatus.NOT_FOUND).build();
			case BAD_SIGNATURE -> ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
			case ACCEPTED -> ResponseEntity.noContent().build();
		};
	}

}
