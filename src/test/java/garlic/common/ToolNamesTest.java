package garlic.common;

import static org.assertj.core.api.Assertions.assertThat;

import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.Test;

/**
 * 프로그램이 알린 이름(clientInfo.name)을 화면에 보일 이름으로 다듬는 규칙(결정 #8). DB 없이 돈다.
 */
class ToolNamesTest {

	@Test
	void 알려진_이름은_Claude_Codex_Gemini로_묶는다() {
		assertThat(ToolNames.label("claude-code")).isEqualTo("Claude");
		assertThat(ToolNames.label(" Claude Code ")).isEqualTo("Claude");
		assertThat(ToolNames.label("claude-code-vscode")).isEqualTo("Claude");
		assertThat(ToolNames.label("codex-mcp-client")).isEqualTo("Codex");
		assertThat(ToolNames.label("Codex")).isEqualTo("Codex");
		assertThat(ToolNames.label("codex_cli_rs")).isEqualTo("Codex");
		assertThat(ToolNames.label("gemini-cli-mcp-client")).isEqualTo("Gemini");
		assertThat(ToolNames.label("GEMINI")).isEqualTo("Gemini");
	}

	@Test
	void 모르는_이름은_글자만_남겨_그대로_보인다() {
		assertThat(ToolNames.label("cursor-vscode")).isEqualTo("cursor-vscode");
		assertThat(ToolNames.label("claude-ai")).isEqualTo("claude-ai");
		assertThat(ToolNames.label("my_agent 1.2")).isEqualTo("my_agent 1.2");
		assertThat(ToolNames.label("  여러   칸\t띄움 ")).isEqualTo("여러 칸 띄움");
		// 꺾쇠, 따옴표, 줄바꿈, 제어 글자, 글자 방향을 바꾸는 글자는 빠진다.
		assertThat(ToolNames.label("<script>alert(1)</script>")).isEqualTo("scriptalert1script");
		assertThat(ToolNames.label("evil\u202Eexe.txt")).isEqualTo("evilexe.txt");
		assertThat(ToolNames.label("a\nb\u0000c\"d'e")).isEqualTo("a bcde");
		assertThat(ToolNames.label("https://evil.example/x")).isEqualTo("httpsevil.examplex");
	}

	@Test
	void 모르는_이름은_30자로_자른다() {
		assertThat(ToolNames.label("a".repeat(100))).isEqualTo("a".repeat(30));
		assertThat(ToolNames.label("가".repeat(31))).hasSize(30);
		// 자른 자리가 빈칸이면 빈칸을 뗀다.
		assertThat(ToolNames.label("a".repeat(29) + " bcd")).isEqualTo("a".repeat(29));
		// 한 글자가 둘로 쪼개지는 글자(이모지 같은 것)도 30자로 센다.
		assertThat(ToolNames.label("𝐀".repeat(40)).codePointCount(0, ToolNames.label("𝐀".repeat(40)).length()))
			.isEqualTo(30);
	}

	@Test
	void 비었거나_남는_것이_없거나_비밀_값처럼_보이면_알_수_없음이다() {
		assertThat(ToolNames.label(null)).isEqualTo(ToolNames.UNKNOWN);
		assertThat(ToolNames.label("")).isEqualTo(ToolNames.UNKNOWN);
		assertThat(ToolNames.label("   ")).isEqualTo(ToolNames.UNKNOWN);
		assertThat(ToolNames.label("<>!@#$%")).isEqualTo(ToolNames.UNKNOWN);
		assertThat(ToolNames.label("garlic_m_" + "x".repeat(30))).isEqualTo(ToolNames.UNKNOWN);
		assertThat(ToolNames.of(null)).isEqualTo(ToolNames.UNKNOWN);
		assertThat(ToolNames.of(new McpSchema.Implementation("codex-mcp-client", "0.1"))).isEqualTo("Codex");
	}

}
