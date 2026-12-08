package garlic.news.service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

import garlic.auth.Caller;
import garlic.news.dto.NewsItemChangeDto;
import garlic.news.dto.NewsRequest;
import garlic.news.dto.NewsResponse;
import garlic.news.dto.NewsTaskChangeDto;
import garlic.news.repository.NewsRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NewsService {

	public static final int MAX = 10;

	private final NewsRepository news;

	private final Clock clock;

	public NewsService(NewsRepository news, Clock clock) {
		this.news = news;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public NewsResponse news(Caller caller, NewsRequest body) {
		long now = this.clock.millis();
		Long since = (body == null) ? null : body.since();
		if (since == null || since >= now) {
			return new NewsResponse(now, List.of(), 0);
		}
		String project = caller.project();
		record Line(long at, long order, String text) {
		}
		List<Line> found = new ArrayList<>();
		for (NewsItemChangeDto r : this.news.itemChanges(project, since, now)) {
			String what = "approve".equals(r.change()) ? "승인됨" : "반려됨";
			found.add(new Line(r.changedAt(), r.id(), "항목(#" + r.itemId() + ") " + what + "(" + r.changedBy() + "): " + r.title()));
		}
		for (NewsTaskChangeDto r : this.news.taskChanges(project, since, now)) {
			found.add(new Line(r.changedAt(), r.id(), "할 일(#" + r.taskId() + ") " + taskChange(r)
					+ "(" + r.changedBy() + "): " + r.title()));
		}
		found.sort((a, b) -> (a.at() != b.at()) ? Long.compare(a.at(), b.at()) : Long.compare(a.order(), b.order()));
		List<String> lines = found.stream().limit(MAX).map(Line::text).toList();
		return new NewsResponse(now, lines, Math.max(0, found.size() - MAX));
	}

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
