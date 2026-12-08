package garlic.login.service;

import java.nio.charset.StandardCharsets;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.util.HtmlUtils;

public final class LoginPages {

	private LoginPages() {
	}

	public static ResponseEntity<String> message(HttpStatus status, String title, String message) {
		String html = "<!doctype html><html lang=\"ko\"><head><meta charset=\"utf-8\">"
				+ "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>Garlic</title></head><body>"
				+ "<main><h1>" + HtmlUtils.htmlEscape(title) + "</h1><p>" + HtmlUtils.htmlEscape(message)
				+ "</p><p><a href=\"/login\">로그인으로 돌아가기</a></p></main></body></html>";
		return ResponseEntity.status(status)
			.contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
			.cacheControl(CacheControl.noStore())
			.body(html);
	}

	public static String safeNext(String next) {
		if (next == null || next.isEmpty() || next.length() > 300 || !next.startsWith("/") || next.contains("//")
				|| next.contains("\\") || !next.matches("[A-Za-z0-9/_.~?=&%-]*") || next.contains("/.")
				|| !safeEscapes(next)) {
			return "/projects";
		}
		return next;
	}

	private static boolean safeEscapes(String next) {
		for (int at = next.indexOf('%'); at >= 0; at = next.indexOf('%', at + 1)) {
			if (at + 2 >= next.length()) {
				return false;
			}
			int high = Character.digit(next.charAt(at + 1), 16);
			int low = Character.digit(next.charAt(at + 2), 16);
			if (high < 0 || low < 0) {
				return false;
			}
			int value = high * 16 + low;
			if (value < 0x20 || value == 0x7F || value == '.' || value == '/' || value == '\\') {
				return false;
			}
		}
		return true;
	}

}
