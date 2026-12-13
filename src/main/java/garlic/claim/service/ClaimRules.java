package garlic.claim.service;

import garlic.common.Inputs;
import garlic.common.Rejection;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

public final class ClaimRules {

	public static final int AREAS_MAX = 10;

	public static final int PATH_MAX = 300;

	public static final int BRANCH_MAX = 200;

	public static final int SUMMARY_MAX = 200;

	public static final int DEFAULT_HOURS = 1;

	public static final int LIFE_HOURS = 24;

	public static final long HOUR = 3_600_000L;

	private ClaimRules() {
	}

	public static List<String> areas(List<String> given, String param) {
		LinkedHashSet<String> areas = new LinkedHashSet<>();
		if (given != null) {
			for (String area : given) {
				if (area != null && !area.isBlank()) {
					areas.add(normalize(area.trim()));
				}
			}
		}
		if (areas.isEmpty()) {
			throw new Rejection("영역이 하나 이상 필요해요.", param + "에 고칠 폴더나 파일의 경로를 저장소 루트 기준으로 적어 주세요. 예: src/server/auth");
		}
		if (areas.size() > AREAS_MAX) {
			throw new Rejection("영역은 한 번에 " + AREAS_MAX + "개까지예요(지금 " + areas.size() + "개).",
					param + "를 줄이거나 공통 상위 폴더 하나로 묶어 다시 불러 주세요.");
		}
		for (String area : areas) {
			checkPath(area, param);
		}
		return new ArrayList<>(areas);
	}

	/**
	 * 경로를 유니코드 NFC로 맞춘다. macOS는 한글 파일 이름을 풀어 쓴 꼴(NFD)로 넘기기도 해서, 등록한 경로와 확인하는 경로의
	 * 글자가 달라 겹침을 놓치지 않게 한다. 등록할 때와 확인할 때 모두 쓴다.
	 */
	public static String normalize(String path) {
		return (path == null) ? null : Normalizer.normalize(path, Normalizer.Form.NFC);
	}

	public static void checkPath(String path, String param) {
		int length = Inputs.length(path);
		if (length < 1 || length > PATH_MAX) {
			throw new Rejection("경로는 1~" + PATH_MAX + "자예요(지금 " + length + "자).", param + "의 경로를 줄여 다시 불러 주세요.");
		}
		String fix = param + "에 저장소 루트 기준 경로를 /로 나눠 적어 주세요. 예: src/server/auth";
		if (path.indexOf('\\') >= 0) {
			throw new Rejection("경로에 \\ 가 있어요(" + path + ").", fix);
		}
		if (path.indexOf('*') >= 0) {
			throw new Rejection("*가 든 경로는 받지 않아요(" + path + ").", param + "에 폴더나 파일 하나를 가리키는 경로를 적어 주세요.");
		}
		if (path.startsWith("/") || path.endsWith("/")) {
			throw new Rejection("경로가 /로 시작하거나 끝나요(" + path + ").", fix);
		}
		String wrapped = "/" + path + "/";
		if (wrapped.contains("//") || wrapped.contains("/./") || wrapped.contains("/../")) {
			throw new Rejection("경로에 빈 칸, ., .. 이 끼어 있어요(" + path + ").", fix);
		}
	}

	public static void checkDepth(String area, String param) {
		if (area.indexOf('/') < 0) {
			throw new Rejection("영역이 너무 넓어요(" + area + "). 최상위 폴더나 최상위 파일 하나는 잡을 수 없어요.",
					param + "에 두 단계 이상 내려간 경로를 적어 주세요. 예: " + area + "/고칠 폴더");
		}
	}

	public static int hours(Integer given, String param) {
		int hours = (given == null) ? DEFAULT_HOURS : given;
		if (hours < 1 || hours > LIFE_HOURS) {
			throw new Rejection("유지 시간은 1~" + LIFE_HOURS + "시간이에요(지금 " + hours + "시간).",
					param + "에 1~" + LIFE_HOURS + " 사이의 숫자를 적거나 비워서 다시 불러 주세요. 표시 하나는 만든 뒤 " + LIFE_HOURS
							+ "시간까지만 살아요.");
		}
		return hours;
	}

	public static void checkBranch(String branch, String param) {
		int length = Inputs.length(branch);
		if (length < 1 || length > BRANCH_MAX) {
			throw new Rejection("브랜치 이름은 1~" + BRANCH_MAX + "자예요(지금 " + length + "자).",
					param + "에 지금 작업하는 git 브랜치 이름을 적어 주세요.");
		}
	}

	public static void checkSummary(String summary, String param) {
		int length = Inputs.length(summary);
		if (length < 1 || length > SUMMARY_MAX) {
			throw new Rejection("하는 일은 1~" + SUMMARY_MAX + "자예요(지금 " + length + "자).", param + " 값을 줄여 다시 불러 주세요.");
		}
	}

	public static long extended(long createdAt, long expiresAt, long now, int hours) {
		long wanted = Math.min(now + hours * HOUR, createdAt + LIFE_HOURS * HOUR);
		return Math.max(wanted, expiresAt);
	}

}
