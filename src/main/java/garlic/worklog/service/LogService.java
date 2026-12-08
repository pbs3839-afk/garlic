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

	public LogListResponse logs(SignedIn me, String project, String role, String q, Integer offset, Integer limit) {
		this.people.requireSeat(project, me);
		String wantedRole = Pages.knownRole(this.settings, project, role);
		int from = Pages.from(offset);
		int count = Pages.count(limit);
		LogPageDto page = this.logs.logs(project, wantedRole, Inputs.optional(q), from, count);
		return new LogListResponse(page.total(), from, count, page.items());
	}

}
