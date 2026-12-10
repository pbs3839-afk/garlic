package garlic.ops.service;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 운영 요약의 한 시간 기록(OpsSnapshots.hourly)을 돌린다. AI 세팅 확인을 꺼도 돌아야 해서 따로 켠다. */
@Configuration
@EnableScheduling
class OpsSchedule {

}
