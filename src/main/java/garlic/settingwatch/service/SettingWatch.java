package garlic.settingwatch.service;

import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import garlic.common.github.GithubFailure;
import garlic.common.github.GithubRateLimit;
import garlic.login.dto.SignedIn;
import garlic.member.repository.SeatRepository;
import garlic.settingwatch.dto.SettingVersionDto;
import garlic.settingwatch.dto.SettingVersionsResponse;
import garlic.settingwatch.dto.VersionNotice;
import garlic.settingwatch.repository.SettingWatchRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** 승인된 세팅의 핀을 맞추고, 오래된 줄만 GitHub에 물어 본다. 요청 경로에서는 부르지 않는다. */
@Service
public class SettingWatch {

	private static final Logger log = LoggerFactory.getLogger(SettingWatch.class);

	private final SettingWatchRepository watches;

	private final ReleaseLookup github;

	private final SeatRepository people;

	private final Clock clock;

	// 같은 저장소를 다시 묻기까지의 간격. 기본 7일
	private final long refreshMillis;

	// 확인이 겹쳐 돌지 않게 한다
	private final AtomicBoolean running = new AtomicBoolean();

	public SettingWatch(SettingWatchRepository watches, ReleaseLookup github, SeatRepository people, Clock clock,
			@Value("${garlic.setting-watch.refresh:7d}") Duration refresh) {
		this.watches = watches;
		this.github = github;
		this.people = people;
		this.clock = clock;
		this.refreshMillis = refresh.toMillis();
	}

	/** 한 시간마다 예약 실행이 부른다. GitHub 릴리스로 확인한다. */
	public void refresh() {
		refresh(this.github);
	}

	/**
	 * 핀을 맞춘 뒤 간격이 지난 줄만 묻는다. 이미 돌고 있으면 아무것도 하지 않는다.
	 *
	 * @param lookup 최신 버전을 묻는 곳. 시험에서는 가짜를 넘긴다
	 */
	public void refresh(ReleaseLookup lookup) {
		if (!this.running.compareAndSet(false, true)) {
			return;
		}
		try {
			reconcile();
			checkDue(lookup);
		}
		finally {
			this.running.set(false);
		}
	}

	/**
	 * 화면에 보일 "더 새 버전이 있는 세팅" 목록. 로그인한 사람에게 해당하는 세팅만 준다.
	 *
	 * @throws garlic.common.ApiError 자리가 없을 때 NOT_FOUND
	 */
	public SettingVersionsResponse versions(SignedIn me, String project) {
		// 자리의 이름으로 그 사람이 고른 선택 세팅을 찾는다
		String person = this.people.requireSeat(project, me).name();
		return new SettingVersionsResponse(notices(project, null, person).stream()
			.map(notice -> new SettingVersionDto(notice.itemId(), notice.pinned(), notice.latest(), notice.notesUrl()))
			.toList());
	}

	/** 더 새 버전이 있는 세팅. 필수 세팅과 그 사람이 고른 선택 세팅만 준다. role이 없으면 모든 역할의 것을 준다. */
	public List<VersionNotice> notices(String project, String role, String person) {
		return this.watches.newer(project, role, person);
	}

	// 승인된 세팅 본문에서 GitHub 저장소와 버전(핀)을 읽어 확인 목록에 맞춘다. 핀이 없어진 세팅은 확인에서 뺀다
	private void reconcile() {
		// 승인된 세팅마다 본문을 읽어 핀을 찾는다. 한 줄이 실패해도 나머지는 한다
		Map<Long, ApprovedSetting> pins = new HashMap<>();
		Map<Long, SettingPin> parsed = new HashMap<>();
		for (ApprovedSetting setting : this.watches.approvedSettings()) {
			guarded(setting.id(), () -> SettingPin.parse(setting.body()).ifPresent(pin -> {
				pins.put(setting.id(), setting);
				parsed.put(setting.id(), pin);
			}));
		}

		// 핀이 있는 세팅은 넣거나 고치고, 목록에 있지만 핀이 없어진 것은 무시로 둔다
		Set<Long> known = new HashSet<>(this.watches.ids());
		for (Map.Entry<Long, SettingPin> entry : parsed.entrySet()) {
			ApprovedSetting setting = pins.get(entry.getKey());
			SettingPin pin = entry.getValue();
			known.remove(setting.id());
			guarded(setting.id(), () -> this.watches.upsert(setting.id(), setting.project(), pin.owner(), pin.repo(),
					pin.pinnedRaw()));
		}
		for (Long id : known) {
			guarded(id, () -> this.watches.ignore(id));
		}
	}

	// 간격이 지난 줄만 GitHub에 묻는다. 같은 저장소는 한 번만 묻고 결과를 나눠 쓴다
	private void checkDue(ReleaseLookup lookup) {
		long now = this.clock.millis();
		List<DueWatch> due = this.watches.due(now - this.refreshMillis);
		Map<String, RemoteRelease> found = new HashMap<>();
		// 실패한 저장소는 같은 줄들에 실패로 적고, 잠깐 실패한 저장소는 이번에는 건너뛰고 다음에 다시 묻는다
		Set<String> failed = new HashSet<>();
		Set<String> later = new HashSet<>();
		for (DueWatch row : due) {
			String key = row.owner() + "\n" + row.repo();
			if (later.contains(key)) {
				continue;
			}
			if (failed.contains(key)) {
				this.watches.record(row.itemId(), null, null, WatchOutcome.FAILED, now, WatchOutcome.FAILED_DETAIL);
				continue;
			}
			RemoteRelease remote = found.get(key);
			if (remote == null && !found.containsKey(key)) {
				try {
					remote = lookup.latest(row.owner(), row.repo());
					found.put(key, remote);
				}
				// 사용 한도에 걸리면 이번 확인을 멈춘다. 남은 줄은 다음 시간에 묻는다
				catch (GithubRateLimit e) {
					return;
				}
				catch (GithubFailure e) {
					if (e.unauthorized()) {
						// 토큰을 고치면 다음 확인에서 바로 다시 묻도록, 실패로 적지 않고 이번 확인을 멈춘다.
						log.warn("세팅 버전 확인: GitHub가 서버 토큰을 거절했다(401). GARLIC_GITHUB_TOKEN을 확인한다.");
						return;
					}
					if (e.temporary()) {
						later.add(key);
						continue;
					}
					failed.add(key);
					this.watches.record(row.itemId(), null, null, WatchOutcome.FAILED, now, WatchOutcome.FAILED_DETAIL);
					continue;
				}
				catch (RuntimeException e) {
					failed.add(key);
					this.watches.record(row.itemId(), null, null, WatchOutcome.FAILED, now, WatchOutcome.FAILED_DETAIL);
					continue;
				}
			}
			RemoteRelease release = remote;
			guarded(row.itemId(), () -> apply(row, release, now));
		}
	}

	// 한 줄에서 난 오류는 로그만 남기고 다음 줄로 넘어간다
	private static void guarded(long itemId, Runnable step) {
		try {
			step.run();
		}
		catch (RuntimeException e) {
			log.warn("세팅 버전 확인에서 한 줄을 건너뛰었다: 항목={} 이유={}", itemId, e.getClass().getSimpleName());
		}
	}

	// 핀과 최신 버전을 견줘 NEWER, CURRENT, UNKNOWN(버전을 읽지 못함) 가운데 하나로 적는다
	private void apply(DueWatch row, RemoteRelease remote, long now) {
		Optional<ReleaseVersion> pinned = ReleaseVersion.parse(row.pinned());
		if (remote.tag().length() > SettingPin.MAX_VERSION) {
			this.watches.record(row.itemId(), null, null, WatchOutcome.UNKNOWN, now, null);
			return;
		}
		Optional<ReleaseVersion> latest = ReleaseVersion.parse(remote.tag());
		if (pinned.isEmpty() || latest.isEmpty()) {
			this.watches.record(row.itemId(), remote.tag(), remote.notesUrl(), WatchOutcome.UNKNOWN, now, null);
			return;
		}
		String outcome = latest.get().compareTo(pinned.get()) > 0 ? WatchOutcome.NEWER : WatchOutcome.CURRENT;
		this.watches.record(row.itemId(), remote.tag(), remote.notesUrl(), outcome, now, null);
	}

}
