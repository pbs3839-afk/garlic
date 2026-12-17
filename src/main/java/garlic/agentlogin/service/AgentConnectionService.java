package garlic.agentlogin.service;

import java.time.Clock;
import java.util.List;

import garlic.agentlogin.dto.AgentConnectionResponse;
import garlic.agentlogin.dto.HostedStartResponse;
import garlic.agentlogin.repository.AgentLoginRepository;
import garlic.common.ApiError;
import garlic.common.ErrorCode;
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

	private final HostedStarts hostedStarts;

	private final Clock clock;

	public AgentConnectionService(AgentLoginRepository logins, SeatRepository people, HostedStarts hostedStarts,
			Clock clock) {
		this.logins = logins;
		this.people = people;
		this.hostedStarts = hostedStarts;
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

	public HostedStartResponse startHosted(SignedIn me, String key, String serviceKey) {
		this.people.requireSeat(key, me);
		HostedService service = HostedService.ofKey(serviceKey)
			.orElseThrow(() -> ApiError.notFound("모르는 서비스예요. claude나 cursor로 시작해 주세요."));
		long endsAt = this.hostedStarts.start(me.userId(), key, service);
		log.info("바깥 서비스 연결 시작: 서비스={} 프로젝트={} 사람={}", service.key(), key, me.userId());
		return new HostedStartResponse(service.key(), endsAt);
	}

	public void revoke(SignedIn me, String key, long id) {
		SeatDto seat = seat(key, me);
		long holder = this.logins.liveOwner(key, id)
			.orElseThrow(() -> ApiError.notFound("연결을 찾지 못했어요. 이미 끊었을 수 있어요. 목록을 새로 고쳐 주세요."));
		if (holder != me.userId() && !seat.owner()) {
			throw new ApiError(ErrorCode.NOT_YOURS, "남의 연결은 프로젝트 주인만 끊을 수 있어요. 주인에게 부탁해 주세요.");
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
