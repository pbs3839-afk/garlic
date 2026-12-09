package garlic.health.controller;

import java.util.Map;

import garlic.health.service.HealthCheck;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {

	private final HealthCheck check;

	public HealthController(HealthCheck check) {
		this.check = check;
	}

	// 서버가 DB까지 붙어 있는지만 답한다. 밖의 가동 확인이 5분마다 부른다.
	@GetMapping("/healthz")
	public ResponseEntity<Map<String, String>> health() {
		boolean up = this.check.up();
		return ResponseEntity.status(up ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE)
			.cacheControl(CacheControl.noStore())
			.body(Map.of("status", up ? "ok" : "down"));
	}

}
