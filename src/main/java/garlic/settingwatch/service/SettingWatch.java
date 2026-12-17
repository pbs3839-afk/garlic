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

	private final long refreshMillis;

	private final AtomicBoolean running = new AtomicBoolean();

	public SettingWatch(SettingWatchRepository watches, ReleaseLookup github, SeatRepository people, Clock clock,
			@Value("${garlic.setting-watch.refresh:7d}") Duration refresh) {
		this.watches = watches;
		this.github = github;
		this.people = people;
		this.clock = clock;
		this.refreshMillis = refresh.toMillis();
	}

	public void refresh() {
		refresh(this.github);
	}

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

	public SettingVersionsResponse versions(SignedIn me, String project) {
		String person = this.people.requireSeat(project, me).name();
		return new SettingVersionsResponse(notices(project, null, person).stream()
			.map(notice -> new SettingVersionDto(notice.itemId(), notice.pinned(), notice.latest(), notice.notesUrl()))
			.toList());
	}

	/** 더 새 버전이 있는 세팅. 필수 세팅과 그 사람이 고른 선택 세팅만 준다. role이 없으면 모든 역할의 것을 준다. */
	public List<VersionNotice> notices(String project, String role, String person) {
		return this.watches.newer(project, role, person);
	}

	private void reconcile() {
		Map<Long, ApprovedSetting> pins = new HashMap<>();
		Map<Long, SettingPin> parsed = new HashMap<>();
		for (ApprovedSetting setting : this.watches.approvedSettings()) {
			guarded(setting.id(), () -> SettingPin.parse(setting.body()).ifPresent(pin -> {
				pins.put(setting.id(), setting);
				parsed.put(setting.id(), pin);
			}));
		}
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

	private void checkDue(ReleaseLookup lookup) {
		long now = this.clock.millis();
		List<DueWatch> due = this.watches.due(now - this.refreshMillis);
		Map<String, RemoteRelease> found = new HashMap<>();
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

	private static void guarded(long itemId, Runnable step) {
		try {
			step.run();
		}
		catch (RuntimeException e) {
			log.warn("세팅 버전 확인에서 한 줄을 건너뛰었다: 항목={} 이유={}", itemId, e.getClass().getSimpleName());
		}
	}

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
