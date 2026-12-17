package garlic.worklog.service;

import garlic.common.Inputs;
import garlic.common.Pages;
import garlic.login.dto.SignedIn;
import garlic.member.repository.SeatRepository;
import garlic.project.repository.ProjectRepository;
import garlic.worklog.dto.LogListResponse;
import garlic.worklog.dto.LogPageDto;
import garlic.worklog.repository.WorkLogRepository;

import org.springframework.stereotype.Service;

/**
 * 사람이 화면에서 보는 작업 기록. 에이전트가 log_work로 남긴 기록을 새것부터 읽는다.
 */
@Service
public class LogService {

	private final SeatRepository people;

	private final WorkLogRepository logs;

	private final ProjectRepository settings;

	public LogService(SeatRepository people, WorkLogRepository logs, ProjectRepository settings) {
		this.people = people;
		this.logs = logs;
		this.settings = settings;
	}

	/**
	 * 작업 기록 한 쪽을 읽는다. 역할과 검색어로 거를 수 있다.
	 *
	 * @param me 로그인한 사람
	 * @param project 프로젝트 키
	 * @param role 이 역할의 기록만 본다. 비우면 모두
	 * @param q 찾을 글자. 비우면 거르지 않는다
	 * @param offset 건너뛸 개수
	 * @param limit 한 쪽의 개수
	 * @return 전체 개수와 이 쪽의 기록
	 * @throws garlic.common.ApiError 자리가 없을 때 NOT_FOUND, 프로젝트에 없는 역할일 때 INVALID
	 */
	public LogListResponse logs(SignedIn me, String project, String role, String q, Integer offset, Integer limit) {
		// 팀원이면 누구나 볼 수 있다
		this.people.requireSeat(project, me);

		// 역할은 프로젝트 세팅에 있는 것만 받는다. 쪽 번호와 크기는 기본값과 한도로 맞춘다
		String wantedRole = Pages.knownRole(this.settings, project, role);
		int from = Pages.from(offset);
		int count = Pages.count(limit);

		// 거른 기록의 전체 개수와 이 쪽의 기록을 같이 읽는다
		LogPageDto page = this.logs.logs(project, wantedRole, Inputs.optional(q), from, count);
		return new LogListResponse(page.total(), from, count, page.items());
	}

}
