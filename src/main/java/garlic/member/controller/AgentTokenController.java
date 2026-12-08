package garlic.member.controller;

import java.util.Map;

import garlic.common.ApiErrors;
import garlic.login.dto.SignedIn;
import garlic.member.dto.ConnectionResponse;
import garlic.member.dto.IssuedAgentTokenResponse;
import garlic.member.dto.NewTokenRequest;
import garlic.member.service.AgentTokenService;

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
public class AgentTokenController {

	private final AgentTokenService service;

	public AgentTokenController(AgentTokenService service) {
		this.service = service;
	}

	// 내 에이전트가 쓸 토큰을 발급한다.
	@PostMapping("/agent-tokens")
	public IssuedAgentTokenResponse issue(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@RequestBody NewTokenRequest request) {
		return this.service.issue(me, key, request);
	}

	// 발급한 토큰으로 에이전트가 접속했는지 알려 준다.
	@GetMapping("/agent-tokens/{id}/connection")
	public ConnectionResponse connection(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@PathVariable long id) {
		return this.service.connection(me, key, id);
	}

	// 에이전트 토큰을 폐기한다.
	@PostMapping("/agent-tokens/{id}/revoke")
	public Map<String, Object> revoke(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key,
			@PathVariable long id) {
		return this.service.revoke(me, key, id);
	}

}
