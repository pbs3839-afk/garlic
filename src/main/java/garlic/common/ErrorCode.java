package garlic.common;

import org.springframework.http.HttpStatus;

/**
 * 로그인한 사람의 화면과 승인 페이지가 받는 거절 코드. 응답의 {@code error} 값과 HTTP 상태를 한 곳에 모은다.
 *
 * <p>화면에 보일 문장은 상황마다 달라서 {@link ApiError}를 던지는 곳에서 적는다. 새 거절은 여기에 먼저 더한다. {@code code}는 화면이
 * 읽는 값이라 바꾸지 않는다.
 */
public enum ErrorCode {

	// 공통
	/** 입력이 형식에 맞지 않는다. */
	INVALID(HttpStatus.BAD_REQUEST, "invalid"),
	/** 토큰이나 비밀번호처럼 보이는 값을 적었다. */
	SECRET(HttpStatus.BAD_REQUEST, "secret"),
	/** 찾는 것이 없거나 볼 수 없다. */
	NOT_FOUND(HttpStatus.NOT_FOUND, "not_found"),
	/** 그 사이 다른 사람이 같은 것을 바꿨다. 다시 불러와야 한다. */
	CHANGED(HttpStatus.CONFLICT, "changed"),
	/** 같은 순간의 다른 요청과 부딪혔다. 다시 하면 된다. */
	BUSY(HttpStatus.CONFLICT, "busy"),
	/** 에이전트 로그인이 몰려 지금은 받지 않는다. */
	LOGIN_BUSY(HttpStatus.SERVICE_UNAVAILABLE, "busy"),
	/** 하루 한도를 넘었다. */
	DAILY_LIMIT(HttpStatus.TOO_MANY_REQUESTS, "daily_limit"),

	// 권한
	/** 프로젝트 주인만 할 수 있다. */
	OWNER_ONLY(HttpStatus.FORBIDDEN, "owner_only"),
	/** 승인자와 주인만 할 수 있다. */
	APPROVER_ONLY(HttpStatus.FORBIDDEN, "approver_only"),
	/** 남의 것이라 만든 사람이나 담당자, 주인만 다룰 수 있다. */
	NOT_YOURS(HttpStatus.FORBIDDEN, "not_yours"),
	/** 이 프로젝트의 팀원이 아니다. */
	NOT_MEMBER(HttpStatus.FORBIDDEN, "not_member"),
	/** 내 공간이 아닌 곳에 프로젝트를 만들려 했다. */
	NOT_YOUR_SPACE(HttpStatus.FORBIDDEN, "not_your_space"),
	/** 초대받은 메일과 로그인한 메일이 다르다. */
	OTHER_EMAIL(HttpStatus.FORBIDDEN, "other_email"),
	/** 이 메일이 다른 구글 계정에 이어져 있다. */
	EMAIL_TAKEN(HttpStatus.FORBIDDEN, "email_taken"),
	/** 화면에서 연결 시작을 누르지 않고 호스팅 에이전트가 로그인하려 했다. */
	HOSTED_NOT_STARTED(HttpStatus.FORBIDDEN, "hosted_not_started"),

	// 계정·공간
	/** 이미 탈퇴한 계정이다. */
	LEFT_ALREADY(HttpStatus.CONFLICT, "left_already"),
	/** 개인 공간이 없다. */
	NO_SPACE(HttpStatus.CONFLICT, "no_space"),
	/** 주인인 프로젝트가 남아 있어 탈퇴할 수 없다. */
	OWNER_OF_PROJECTS(HttpStatus.CONFLICT, "owner_of_projects"),

	// 프로젝트
	/** 이미 쓰는 프로젝트 키다. */
	KEY_TAKEN(HttpStatus.CONFLICT, "key_taken"),
	/** 주인인 프로젝트 수가 한도다. */
	TOO_MANY_PROJECTS(HttpStatus.CONFLICT, "too_many_projects"),
	/** 이미 닫힌 프로젝트다. */
	CLOSED_ALREADY(HttpStatus.CONFLICT, "closed_already"),
	/** 닫히지 않은 프로젝트를 다시 열려 했다. */
	NOT_CLOSED(HttpStatus.CONFLICT, "not_closed"),
	/** 다시 열 수 있는 기간이 지났다. */
	TOO_LATE(HttpStatus.CONFLICT, "too_late"),
	/** 확인으로 적은 프로젝트 이름이 다르다. */
	NAME_DIFFERS(HttpStatus.CONFLICT, "name_differs"),

	// 팀원·초대
	/** 이미 이 프로젝트에 있는 메일이다. */
	ALREADY_IN(HttpStatus.CONFLICT, "already_in"),
	/** 이 메일에 열린 초대가 이미 있다. */
	INVITED_ALREADY(HttpStatus.CONFLICT, "invited_already"),
	/** 열린 초대 수가 한도다. */
	TOO_MANY_INVITES(HttpStatus.CONFLICT, "too_many_invites"),
	/** 이미 끝난 초대다. */
	INVITE_CLOSED(HttpStatus.CONFLICT, "invite_closed"),
	/** 주인의 자리는 바꿀 수 없다. */
	OWNER_FIXED(HttpStatus.CONFLICT, "owner_fixed"),

	// 에이전트 토큰·연결
	/** 토큰 수가 한도다. */
	TOO_MANY_TOKENS(HttpStatus.CONFLICT, "too_many_tokens"),
	/** 붙인 에이전트 수가 한도다. */
	TOO_MANY_LOGINS(HttpStatus.CONFLICT, "too_many_logins"),
	/** 폐기한 토큰이다. */
	REVOKED(HttpStatus.CONFLICT, "revoked"),
	/** 이미 폐기한 토큰이다. */
	REVOKED_ALREADY(HttpStatus.CONFLICT, "revoked_already"),

	// 팀 지식
	/** 제목이 같은 따르는 중인 항목이 있다. */
	TITLE_TAKEN(HttpStatus.CONFLICT, "title_taken"),
	/** 바꾸려던 항목을 이미 다른 항목이 대신한다. */
	REPLACED_ALREADY(HttpStatus.CONFLICT, "replaced_already"),
	/** 이미 폐기된 항목이다. */
	RETIRED_ALREADY(HttpStatus.CONFLICT, "retired_already"),
	/** 따르는 중인 항목이 아니라 지키는 수단을 정할 수 없다. */
	NOT_BINDING(HttpStatus.CONFLICT, "not_binding"),

	// 세팅
	/** 이름이 같은 묶음이 있다. */
	LABEL_TAKEN(HttpStatus.CONFLICT, "label_taken"),
	/** 승인되지 않은 세팅이라 고를 수 없다. */
	NOT_USABLE(HttpStatus.CONFLICT, "not_usable"),
	/** 필수 세팅이라 고르거나 풀 수 없다. */
	REQUIRED(HttpStatus.CONFLICT, "required"),

	// 할 일·작업 중 표시
	/** 남이 맡은 일이다. */
	TAKEN(HttpStatus.CONFLICT, "taken"),
	/** 아무도 맡지 않은 일이다. */
	NOT_TAKEN(HttpStatus.CONFLICT, "not_taken"),
	/** 이미 끝냈거나 취소한 일이다. */
	CLOSED(HttpStatus.CONFLICT, "closed"),
	/** 이미 풀린 작업 중 표시다. */
	RELEASED_ALREADY(HttpStatus.CONFLICT, "released_already");

	private final HttpStatus status;

	private final String code;

	ErrorCode(HttpStatus status, String code) {
		this.status = status;
		this.code = code;
	}

	public HttpStatus status() {
		return this.status;
	}

	public String code() {
		return this.code;
	}

}
