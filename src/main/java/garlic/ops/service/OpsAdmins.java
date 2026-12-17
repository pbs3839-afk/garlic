package garlic.ops.service;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import garlic.auth.Caller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 운영 요약을 읽을 수 있는 사람. 환경 변수 GARLIC_OPS_ADMINS에 "프로젝트/이름"을 쉼표로 적는다. 예: garlic/pbs3839.
 * 비어 있으면 아무도 읽지 못한다. 이름은 토큰 주인의 이름(brief의 "호출한 사람")이다.
 */
@Component
public class OpsAdmins {

	private final Set<String> allowed;

	// "프로젝트키/이름" 모양만 받고 나머지는 버린다
	public OpsAdmins(@Value("${garlic.ops.admins:}") String admins) {
		this.allowed = Arrays.stream(admins.split(","))
			.map(String::trim)
			.filter(s -> s.matches("[a-z0-9][a-z0-9_-]{0,39}/.+"))
			.collect(Collectors.toUnmodifiableSet());
	}

	/** 토큰의 프로젝트와 주인이 목록에 있으면 true. */
	public boolean allows(Caller caller) {
		return caller != null && this.allowed.contains(caller.project() + "/" + caller.member());
	}

}
