package garlic.agentlogin.controller;

import java.util.List;

import garlic.agentlogin.dto.AgentConnectionResponse;
import garlic.agentlogin.dto.CursorStartResponse;
import garlic.agentlogin.service.AgentConnectionService;
import garlic.common.ApiErrors;
import garlic.login.dto.SignedIn;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

@ApiErrors.Applies
@RestController
public class AgentConnectionController {

	private final AgentConnectionService service;

	public AgentConnectionController(AgentConnectionService service) {
		this.service = service;
	}

	// 이 프로젝트에 OAuth로 로그인한 에이전트 연결 목록을 준다.
	@GetMapping("/api/projects/{key}/agent-logins")
	public List<AgentConnectionResponse> list(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key) {
		return this.service.list(me, key);
	}

	// 10분 안에 시작한 Cursor 클라우드 로그인만 붙일 수 있게 표시한다.
	@PostMapping("/api/projects/{key}/agent-logins/cursor-start")
	public CursorStartResponse startCursor(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key) {
		return this.service.startCursor(me, key);
	}

	// 에이전트 연결 하나를 끊는다.
	@PostMapping("/api/projects/{key}/agent-logins/{id}/revoke")
	public ResponseEntity<Void> revoke(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@PathVariable long id) {
		this.service.revoke(me, key, id);
		return ResponseEntity.noContent().build();
	}

}
