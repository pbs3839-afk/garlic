package garlic.item.service;

import java.util.List;

import garlic.common.HiddenLetters;
import garlic.common.Inputs;
import garlic.common.Rejection;
import garlic.common.Secrets;
import garlic.item.dto.GuardDto;

/**
 * 규칙을 지키는 수단(GuardDto)의 값과 뜻. 도구와 웹이 같이 쓴다.
 *
 * <p>
 * lint와 test는 PR마다 CI가 돌린다고 승인자가 확인한 검사다. brief는 이런 규칙의 제목을 빼고 검사 위치만 싣는다. hook은 에이전트
 * 도구의 훅이라 도구마다 돌지 않을 수 있어서, brief에 제목을 그대로 싣고 훅 위치만 덧붙인다.
 */
public final class Guards {

	public static final String LINT = "lint";

	public static final String TEST = "test";

	public static final String HOOK = "hook";

	public static final List<String> KINDS = List.of(LINT, TEST, HOOK);

	public static final int CHECK_MAX = 300;

	private Guards() {
	}

	/** 둘 다 비었으면 null(글 규칙). 하나만 적었거나 값이 틀리면 거절한다. */
	public static GuardDto of(String kind, String check) {
		String k = Inputs.text(kind);
		String c = HiddenLetters.text(check);
		if (k.isEmpty() && c.isEmpty()) {
			return null;
		}
		if (!KINDS.contains(k)) {
			throw new Rejection("지키는 수단은 " + String.join(", ", KINDS) + " 가운데 하나다(지금 \"" + k + "\").",
					"기계 검사가 없으면 guard와 check를 둘 다 비우고, 있으면 guard에 " + String.join(", ", KINDS) + " 가운데 하나를 적는다.");
		}
		int length = Inputs.length(c);
		if (length < 1 || length > CHECK_MAX) {
			throw new Rejection("검사 위치는 1~" + CHECK_MAX + "자다(지금 " + length + "자).",
					"check에 검사 파일 경로나 CI 잡 이름을 적는다. 예: .github/workflows/test.yml의 server 잡");
		}
		Secrets.checkNoSecrets(c);
		return new GuardDto(k, c);
	}

	/** 사람이 읽는 이름. */
	public static String label(String kind) {
		return switch (kind) {
			case LINT -> "린트";
			case TEST -> "시험";
			case HOOK -> "훅";
			default -> kind;
		};
	}

}
