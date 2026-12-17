package garlic.claim.service;

import garlic.common.Inputs;
import garlic.common.Rejection;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 작업 중 표시의 입력 규칙과 한도. claim_area, release_area, log_work와 경로 확인이 같이 쓴다. 어기면 {@link Rejection}을 던진다.
 */
public final class ClaimRules {

	// 한 번에 걸 수 있는 영역 수
	public static final int AREAS_MAX = 10;

	public static final int PATH_MAX = 300;

	public static final int BRANCH_MAX = 200;

	public static final int SUMMARY_MAX = 200;

	// 유지 시간을 안 적었을 때의 시간
	public static final int DEFAULT_HOURS = 1;

	// 표시 하나가 만든 뒤 살 수 있는 가장 긴 시간. 늘려도 이보다 길어지지 않는다
	public static final int LIFE_HOURS = 24;

	public static final long HOUR = 3_600_000L;

	private ClaimRules() {
	}

	/**
	 * 받은 영역에서 빈 값과 중복을 빼고 NFC로 맞춘다. 순서는 받은 대로다.
	 *
	 * @param given 에이전트가 적은 영역
	 * @param param 거절 문장에 넣을 인자 이름
	 * @return 검사를 통과한 영역
	 * @throws Rejection 영역이 없거나 {@value #AREAS_MAX}개를 넘거나 경로 형식이 틀릴 때
	 */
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

	/** 저장소 루트 기준의 / 경로인지 본다. \, *, 앞뒤 /, 빈 칸, ., ..를 받지 않는다. */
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

	/** 최상위 폴더나 파일 하나처럼 너무 넓은 영역을 받지 않는다. */
	public static void checkDepth(String area, String param) {
		if (area.indexOf('/') < 0) {
			throw new Rejection("영역이 너무 넓어요(" + area + "). 최상위 폴더나 최상위 파일 하나는 잡을 수 없어요.",
					param + "에 두 단계 이상 내려간 경로를 적어 주세요. 예: " + area + "/고칠 폴더");
		}
	}

	/** 유지 시간. 비우면 {@value #DEFAULT_HOURS}시간이고 1~{@value #LIFE_HOURS}시간만 받는다. */
	public static int hours(Integer given, String param) {
		int hours = (given == null) ? DEFAULT_HOURS : given;
		if (hours < 1 || hours > LIFE_HOURS) {
			throw new Rejection("유지 시간은 1~" + LIFE_HOURS + "시간이에요(지금 " + hours + "시간).",
					param + "에 1~" + LIFE_HOURS + " 사이의 숫자를 적거나 비워서 다시 불러 주세요. 표시 하나는 만든 뒤 " + LIFE_HOURS
							+ "시간까지만 살아요.");
		}
		return hours;
	}

	/** 브랜치 이름이 1~{@value #BRANCH_MAX}자인지 본다. */
	public static void checkBranch(String branch, String param) {
		int length = Inputs.length(branch);
		if (length < 1 || length > BRANCH_MAX) {
			throw new Rejection("브랜치 이름은 1~" + BRANCH_MAX + "자예요(지금 " + length + "자).",
					param + "에 지금 작업하는 git 브랜치 이름을 적어 주세요.");
		}
	}

	/** 하는 일이 1~{@value #SUMMARY_MAX}자인지 본다. */
	public static void checkSummary(String summary, String param) {
		int length = Inputs.length(summary);
		if (length < 1 || length > SUMMARY_MAX) {
			throw new Rejection("하는 일은 1~" + SUMMARY_MAX + "자예요(지금 " + length + "자).", param + " 값을 줄여 다시 불러 주세요.");
		}
	}

	/**
	 * 늘린 만료 시각. 지금부터 hours시간 뒤로 늘리되 만든 뒤 {@value #LIFE_HOURS}시간을 넘지 않고, 지금 만료보다 줄지 않는다.
	 */
	public static long extended(long createdAt, long expiresAt, long now, int hours) {
		long wanted = Math.min(now + hours * HOUR, createdAt + LIFE_HOURS * HOUR);
		return Math.max(wanted, expiresAt);
	}

}
