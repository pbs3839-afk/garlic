package garlic.news.service;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import garlic.auth.Caller;
import garlic.news.dto.NewsItemChangeDto;
import garlic.news.dto.NewsRequest;
import garlic.news.dto.NewsResponse;
import garlic.news.dto.NewsTaskChangeDto;
import garlic.news.repository.NewsRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 에이전트가 쉬는 사이 바뀐 팀 소식. 훅(news)이 세션을 시작할 때 마지막으로 물은 시각 뒤의 승인·반려와 할 일 변화를 묻는다.
 */
@Service
public class NewsService {

	// 한 번에 알리는 소식 수. 넘치는 것은 개수만 센다
	public static final int MAX = 10;

	/** since가 이보다 오래되면 여기까지만 본다. */
	static final Duration LOOK_BACK = Duration.ofDays(7);

	private final NewsRepository news;

	private final Clock clock;

	public NewsService(NewsRepository news, Clock clock) {
		this.news = news;
		this.clock = clock;
	}

	/**
	 * since 뒤에 바뀐 항목과 할 일을 새것부터 {@value #MAX}개까지 오래된 순으로 돌려준다.
	 *
	 * @param caller 토큰으로 확인한 에이전트
	 * @param body 마지막으로 물은 시각(since). 비우면 처음 묻는 것이다
	 * @return 지금 시각(다음에 since로 보낼 값), 소식 문장, 다 못 보여 준 소식 수
	 */
	@Transactional(readOnly = true)
	public NewsResponse news(Caller caller, NewsRequest body) {
		long now = this.clock.millis();

		// 처음 묻거나 since가 지금보다 뒤면 소식 없이 지금 시각만 돌려준다
		Long given = (body == null) ? null : body.since();
		if (given == null || given >= now) {
			return new NewsResponse(now, List.of(), 0);
		}
		// 오래 쉰 컴퓨터가 아주 옛 시각을 보내도 지난 7일 것만 센다.
		long since = Math.max(given, now - LOOK_BACK.toMillis());
		String project = caller.project();
		record Line(long at, long order, String text) {
		}
		// 새것부터 MAX개만 고른다. 넘치는 것은 오래된 쪽이라 "이전 N건"으로 센다. 훅은 받은 now부터 다시 묻기 때문에
		// 새것을 빼고 넘기면 그 일은 다시는 알리지 못한다.
		List<Line> found = new ArrayList<>();
		for (NewsItemChangeDto r : this.news.itemChanges(project, since, now, MAX)) {
			found.add(new Line(r.changedAt(), r.id(), "항목(#" + r.itemId() + ") " + itemChange(r) + "(" + r.changedBy() + "): "
					+ r.title()));
		}
		for (NewsTaskChangeDto r : this.news.taskChanges(project, since, now, MAX)) {
			found.add(new Line(r.changedAt(), r.id(), "할 일(#" + r.taskId() + ") " + taskChange(r)
					+ "(" + r.changedBy() + "): " + r.title()));
		}
		// 두 목록을 합쳐 새것부터 줄 세우고 MAX개만 남긴 뒤, 읽기 좋게 오래된 순으로 뒤집는다
		found.sort((a, b) -> (a.at() != b.at()) ? Long.compare(b.at(), a.at()) : Long.compare(b.order(), a.order()));
		List<Line> newest = new ArrayList<>(found.subList(0, Math.min(MAX, found.size())));
		Collections.reverse(newest);
		// 못 보여 준 소식 수를 알리려고 전체를 센다
		int total = this.news.countItemChanges(project, since, now) + this.news.countTaskChanges(project, since, now);
		return new NewsResponse(now, newest.stream().map(Line::text).toList(), Math.max(0, total - newest.size()));
	}

	/** 승인 대기에서 폐기된 것은 기록에 늘 reject로 남는다. 적은 사람이 스스로 거둔 것이면 반려가 아니라 거둠으로 알린다. */
	private static String itemChange(NewsItemChangeDto r) {
		if ("approve".equals(r.change())) {
			return "승인됨";
		}
		return r.changedBy().equals(r.author()) ? "거둠" : "반려됨";
	}

	// 할 일 기록의 change 값을 사람이 읽는 말로 바꾼다
	private static String taskChange(NewsTaskChangeDto r) {
		return switch (r.change()) {
			case "create" -> "새로 생김" + ((r.role() != null) ? ", 파트 " + r.role() : ", 파트 없음");
			case "take" -> "가져감";
			case "release" -> "내려놓음";
			case "done" -> "끝남";
			default -> "취소됨";
		};
	}

}
