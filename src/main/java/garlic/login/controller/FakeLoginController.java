package garlic.login.controller;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;

import garlic.login.config.LoginSettings;
import garlic.login.service.FakeProvider;
import garlic.login.service.GoogleProvider;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

@RestController
public class FakeLoginController {

	private final LoginSettings settings;

	public FakeLoginController(LoginSettings settings) {
		this.settings = settings;
	}

	// 개발용 가짜 구글 로그인 화면을 보여 준다.
	@GetMapping(FakeProvider.AUTHORIZE)
	public ResponseEntity<String> form(HttpServletRequest request, @RequestParam Map<String, String> query) {
		if (fake().isEmpty() || !this.settings.redirectUri(request).equals(query.get("redirect_uri"))) {
			return ResponseEntity.notFound().build();
		}
		StringBuilder hidden = new StringBuilder();
		for (String name : new String[] { "redirect_uri", "state", "nonce", "code_challenge" }) {
			hidden.append("<input type=\"hidden\" name=\"").append(name).append("\" value=\"")
				.append(HtmlUtils.htmlEscape(query.getOrDefault(name, ""))).append("\">");
		}
		String html = "<!doctype html><html lang=\"ko\"><head><meta charset=\"utf-8\"><title>가짜 로그인</title></head><body>"
				+ "<main><h1>가짜 로그인</h1><p>시험과 로컬 확인용이에요. 진짜 구글이 아니에요.</p>"
				+ "<form method=\"post\" action=\"" + FakeProvider.AUTHORIZE + "\">" + hidden
				+ "<p><label>메일 <input name=\"email\" type=\"email\" required autofocus></label></p>"
				+ "<p><label>이름 <input name=\"name\"></label></p>"
				+ "<p><label><input type=\"checkbox\" name=\"verified\" value=\"true\" checked> 확인된 메일</label></p>"
				+ "<p><button type=\"submit\">로그인</button></p></form></main></body></html>";
		return ResponseEntity.ok()
			.contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
			.cacheControl(CacheControl.noStore())
			.body(html);
	}

	// 개발용 가짜 구글 로그인을 마치고 콜백 주소로 돌려보낸다.
	@PostMapping(FakeProvider.AUTHORIZE)
	public ResponseEntity<String> grant(HttpServletRequest request, @RequestParam Map<String, String> form) {
		String redirectUri = form.get("redirect_uri");
		if (fake().isEmpty() || !this.settings.redirectUri(request).equals(redirectUri)) {
			return ResponseEntity.notFound().build();
		}
		String email = form.getOrDefault("email", "").trim();
		if (!email.matches("^[^@\\s]+@[^@\\s]+$") || email.length() > 320) {
			return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("메일 모양이 틀렸어요.");
		}
		String code = fake().get().grant(email, form.getOrDefault("name", "").trim(),
				"true".equals(form.get("verified")), form.getOrDefault("nonce", ""),
				form.getOrDefault("code_challenge", ""), redirectUri);
		Map<String, String> back = new LinkedHashMap<>();
		back.put("code", code);
		back.put("state", form.getOrDefault("state", ""));
		return ResponseEntity.status(HttpStatus.FOUND)
			.header(HttpHeaders.LOCATION, redirectUri + "?" + GoogleProvider.form(back))
			.build();
	}

	private Optional<FakeProvider> fake() {
		return this.settings.provider().filter(FakeProvider.class::isInstance).map(FakeProvider.class::cast);
	}

}
