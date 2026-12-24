package garlic.task.service;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/**
 * 할 일의 기간(시작일~마감). 둘 다 비워도 되고 하나만 적어도 된다. 둘 다 적으면 시작일이 마감보다 늦지 않다.
 * 화면(TaskService)과 할 일 만들기(CreateTaskService)가 같이 쓴다. 거절 문장은 부른 쪽이 자기 말투로 쓴다.
 */
public record TaskDates(LocalDate startOn, LocalDate dueOn) {

	/** 무엇이 틀렸는지. */
	public enum Problem {

		START_FORMAT, DUE_FORMAT, ORDER

	}

	public static final class Invalid extends RuntimeException {

		private final Problem problem;

		Invalid(Problem problem) {
			super(problem.name());
			this.problem = problem;
		}

		public Problem problem() {
			return this.problem;
		}

	}

	/** "2026-12-01" 모양의 글을 읽는다. null이나 빈칸은 날짜 없음이다. 연도는 MySQL DATE가 담는 1000~9999만 받는다. */
	public static TaskDates parse(String startText, String dueText) {
		LocalDate start = date(startText, Problem.START_FORMAT);
		LocalDate due = date(dueText, Problem.DUE_FORMAT);
		if (start != null && due != null && start.isAfter(due)) {
			throw new Invalid(Problem.ORDER);
		}
		return new TaskDates(start, due);
	}

	private static LocalDate date(String text, Problem problem) {
		if (text == null || text.isBlank()) {
			return null;
		}
		LocalDate date;
		try {
			date = LocalDate.parse(text.trim());
		}
		catch (DateTimeParseException e) {
			throw new Invalid(problem);
		}
		if (date.getYear() < 1000 || date.getYear() > 9999) {
			throw new Invalid(problem);
		}
		return date;
	}

}
