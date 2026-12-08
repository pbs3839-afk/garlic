package garlic.agentlogin.service;

import java.time.Clock;
import java.util.List;

import garlic.agentlogin.dto.AgentConnectionResponse;
import garlic.agentlogin.dto.CursorStartResponse;
import garlic.agentlogin.repository.AgentLoginRepository;
import garlic.common.ApiError;
import garlic.login.dto.SignedIn;
import garlic.member.dto.SeatDto;
import garlic.member.repository.SeatRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class AgentConnectionService {

	private static final Logger log = LoggerFactory.getLogger(AgentConnectionService.class);

	private final AgentLoginRepository logins;

	private final SeatRepository people;

	private final CursorStarts cursorStarts;

	private final Clock clock;

	public AgentConnectionService(AgentLoginRepository logins, SeatRepository people, CursorStarts cursorStarts,
			Clock clock) {
		this.logins = logins;
		this.people = people;
		this.cursorStarts = cursorStarts;
		this.clock = clock;
	}

	public List<AgentConnectionResponse> list(SignedIn me, String key) {
		SeatDto seat = seat(key, me);
		return this.logins.live(key, seat.owner() ? null : me.userId(), this.clock.millis())
			.stream()
			.map(row -> new AgentConnectionResponse(row.id(), row.person(), row.userId() == me.userId(), row.clientName(),
					row.scope(), row.createdAt(), row.lastUsedAt(), row.endsAt()))
			.toList();
	}

	public CursorStartResponse startCursor(SignedIn me, String key) {
		this.people.requireSeat(key, me);
		long endsAt = this.cursorStarts.start(me.userId(), key);
		log.info("Cursor 클라우드 연결 시작: 프로젝트={} 사람={}", key, me.userId());
		return new CursorStartResponse(endsAt);
	}

	public void revoke(SignedIn me, String key, long id) {
		SeatDto seat = seat(key, me);
		long holder = this.logins.liveOwner(key, id)
			.orElseThrow(() -> ApiError.notFound("연결을 찾지 못했어요. 이미 끊었을 수 있어요. 목록을 새로 고쳐 주세요."));
		if (holder != me.userId() && !seat.owner()) {
			throw ApiError.forbidden("not_yours", "남의 연결은 프로젝트 주인만 끊을 수 있어요. 주인에게 부탁해 주세요.");
		}
		this.logins.revoke(id, seat.name(), "person", this.clock.millis());
		log.info("사람이 에이전트 연결을 끊음: 프로젝트={} 연결={} 끊은 사람={}", key, id, me.userId());
	}

	private SeatDto seat(String key, SignedIn me) {
		if (!OAuthRules.projectKey(key)) {
			throw ApiError.notFound("프로젝트를 찾지 못했어요. 주소를 확인해 주세요.");
		}
		return this.people.seat(key, me.userId())
			.filter(SeatDto::active)
			.orElseThrow(() -> ApiError.notFound("프로젝트를 찾지 못했어요. 주소를 확인해 주세요."));
	}

}
