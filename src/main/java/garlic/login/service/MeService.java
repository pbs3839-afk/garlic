package garlic.login.service;

import java.util.List;

import garlic.login.dto.AccountResponse;
import garlic.login.dto.MeResponse;
import garlic.login.dto.SignedIn;
import garlic.login.dto.SpaceResponse;
import garlic.login.repository.UserRepository;
import garlic.member.repository.SeatRepository;
import garlic.project.dto.ProjectSummaryResponse;

import org.springframework.stereotype.Service;

@Service
public class MeService {

	private final UserRepository users;

	private final SeatRepository people;

	public MeService(UserRepository users, SeatRepository people) {
		this.users = users;
		this.people = people;
	}

	public AccountResponse me(SignedIn me) {
		List<SpaceResponse> spaces = this.users.spaces(me.userId())
			.stream()
			.map(space -> new SpaceResponse(Long.toString(space.id()), space.kind(), space.name()))
			.toList();
		List<ProjectSummaryResponse> mine = this.people.projectsOf(me.userId())
			.stream()
			.map(p -> new ProjectSummaryResponse(p.key(), p.label(), ProjectSummaryResponse.id(p.spaceId()), p.role(),
					p.closed()))
			.toList();
		return new AccountResponse(new MeResponse(me.name(), me.email()), spaces, mine, me.csrf());
	}

}
