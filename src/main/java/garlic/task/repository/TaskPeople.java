package garlic.task.repository;

import java.util.List;

/** 할 일 목록을 담당자로 거르는 조건. 이름도 담당 없음도 고르지 않았으면 모두를 보인다. */
public record TaskPeople(List<String> names, boolean unassigned) {

	public static final TaskPeople ANYONE = new TaskPeople(List.of(), false);

	public boolean anyone() {
		return this.names.isEmpty() && !this.unassigned;
	}

}
