package garlic.login.service;

import java.nio.charset.StandardCharsets;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.util.HtmlUtils;

/** 로그인 도중에 서버가 직접 보여 주는 화면과, 로그인 뒤에 돌아갈 주소 확인. */
public final class LoginPages {

	private LoginPages() {
	}

	/** 제목과 한 문장만 있는 화면. 글은 HTML로 읽히지 않게 바꿔 넣는다. */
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

	/**
	 * 로그인 뒤에 돌아갈 주소를 확인한다. 바깥 사이트로 보내는 주소를 막으려고 이 서버 안의 경로만 받는다.
	 *
	 * @param next 받은 주소
	 * @return 안전하면 그대로, 아니면 /projects
	 */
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
