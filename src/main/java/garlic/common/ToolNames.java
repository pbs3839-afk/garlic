package garlic.common;

import java.util.Locale;

import io.modelcontextprotocol.spec.McpSchema;

/**
 * 에이전트가 MCP에 붙을 때 스스로 알린 프로그램 이름(initialize의 clientInfo.name)을 화면에 보일 이름으로 다듬는다(결정 #8).
 *
 * <p>이 이름은 프로그램이 스스로 적은 값이라 속일 수 있다. 보여 주기용으로만 쓰고 권한이나 담당을 정하는 데는 쓰지 않는다.
 * 누가 했는지는 토큰의 주인이 정한다.
 *
 * <ul>
 * <li>알려진 이름은 묶는다. claude-code는 Claude, codex로 시작하면 Codex, gemini로 시작하면 Gemini다.</li>
 * <li>모르는 이름은 글자, 숫자, 빈칸, -, _, . 만 남기고 {@value #MAX}자로 자른다.</li>
 * <li>비었거나 다듬고 남은 것이 없거나 비밀 값처럼 보이면 {@value #UNKNOWN}이다.</li>
 * </ul>
 */
public final class ToolNames {

	public static final String CLAUDE = "Claude";

	public static final String CODEX = "Codex";

	public static final String GEMINI = "Gemini";

	public static final String UNKNOWN = "알 수 없음";

	/** 모르는 이름을 자르는 길이. DB의 열(tool, VARCHAR(40))보다 짧다. */
	public static final int MAX = 30;

	private ToolNames() {
	}

	/** MCP 세션의 clientInfo에서 이름을 꺼내 다듬는다. clientInfo가 없으면 {@value #UNKNOWN}이다. */
	public static String of(McpSchema.Implementation clientInfo) {
		return label(clientInfo == null ? null : clientInfo.name());
	}

	/** 프로그램이 알린 이름을 화면에 보일 이름으로 다듬는다. 늘 1~{@value #MAX}자의 글을 돌려준다. */
	public static String label(String name) {
		if (name == null || name.isBlank()) {
			return UNKNOWN;
		}
		String key = name.trim().toLowerCase(Locale.ROOT).replace(' ', '-').replace('_', '-');
		if (key.equals("claude-code") || key.startsWith("claude-code-")) {
			return CLAUDE;
		}
		if (key.startsWith("codex")) {
			return CODEX;
		}
		if (key.startsWith("gemini")) {
			return GEMINI;
		}
		if (Secrets.looksLikeSecret(name)) {
			return UNKNOWN;
		}
		StringBuilder kept = new StringBuilder();
		boolean space = false;
		int count = 0;
		for (int i = 0; i < name.length() && count < MAX;) {
			int c = name.codePointAt(i);
			i += Character.charCount(c);
			if (Character.isLetterOrDigit(c) || c == '-' || c == '_' || c == '.') {
				if (space && !kept.isEmpty()) {
					kept.append(' ');
					count++;
					if (count >= MAX) {
						break;
					}
				}
				kept.appendCodePoint(c);
				count++;
				space = false;
			}
			else if (Character.isWhitespace(c) || Character.isSpaceChar(c)) {
				space = true;
			}
		}
		String result = kept.toString().strip();
		return result.isEmpty() ? UNKNOWN : result;
	}

}
