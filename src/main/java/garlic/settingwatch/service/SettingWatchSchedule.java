package garlic.settingwatch.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** 한 시간마다 깨고, 저장소마다 확인 간격이 지나지 않았으면 GitHub를 부르지 않는다. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "garlic.setting-watch.enabled", havingValue = "true", matchIfMissing = true)
public class SettingWatchSchedule {

	private final SettingWatch watch;

	public SettingWatchSchedule(SettingWatch watch) {
		this.watch = watch;
	}

	@Scheduled(fixedDelayString = "${garlic.setting-watch.delay:PT1H}",
			initialDelayString = "${garlic.setting-watch.initial-delay:PT5M}")
	public void tick() {
		this.watch.refresh();
	}

}
