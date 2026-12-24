package garlic.brief.service;

import java.util.List;

import garlic.brief.dto.BriefSectionDto;
import garlic.common.Inputs;

/**
 * brief를 에이전트에게 줄 한 편의 글로 쓴다. {@value #MAX}자를 넘으면 뒤 구역부터 한 줄씩 줄인다.
 */
public final class BriefText {

	// brief 한 편의 최대 글자 수(코드 포인트). 에이전트의 토큰을 아끼려는 한도다
	public static final int MAX = 6000;

	private BriefText() {
	}

	/**
	 * 머리말과 구역들로 brief 글을 쓴다. 넘치면 줄일 수 있는 구역을 뒤에서부터 한 줄씩 뺀다. 먼저 구역마다 남길 줄 수(keep)는
	 * 지키며 줄이고, 그래도 넘치면 keep까지 줄인다. 줄이지 않는 구역만으로 넘치면 다 싣고 경고 한 줄을 붙인다.
	 *
	 * @param header 맨 위 머리말
	 * @param sections 싣는 차례대로 놓인 구역
	 * @return 에이전트에게 줄 글
	 */
	public static String render(String header, List<BriefSectionDto> sections) {
		// 처음에는 모든 구역을 다 싣는다
		int[] shown = sections.stream().mapToInt(section -> section.entries().size()).toArray();
		String text = write(header, null, sections, shown);
		boolean floors = true;
		while (length(text) > MAX) {
			// 뒤에서부터 줄일 수 있는 구역을 찾는다
			int last = lastCuttable(sections, shown, floors);
			if (last < 0) {
				// keep을 지키며 더 줄일 곳이 없으면 keep 아래로도 줄인다
				if (floors) {
					floors = false;
					continue;
				}
				// 줄이지 않는 구역만 남았다. 자르지 않고 경고와 함께 다 싣는다
				String warning = "줄이지 않는 구역만으로 6,000자를 넘었다(" + length(text)
						+ "자). 줄이지 않고 다 실었다. 지켜야 할 것이나 살아 있는 표시가 너무 많다는 뜻이니 사람에게 알린다.";
				return write(header, warning, sections, shown);
			}
			// 그 구역에서 한 줄 빼고 다시 쓴다
			shown[last]--;
			text = write(header, null, sections, shown);
		}
		return text;
	}

	// 줄일 수 있는 마지막 구역의 번호. floors면 그 구역의 keep 줄은 남긴다. 없으면 -1
	private static int lastCuttable(List<BriefSectionDto> sections, int[] shown, boolean floors) {
		for (int i = sections.size() - 1; i >= 0; i--) {
			int floor = floors ? sections.get(i).keep() : 0;
			if (sections.get(i).canCut() && shown[i] > floor) {
				return i;
			}
		}
		return -1;
	}

	// 실은 줄에는 팀원이 적은 글이 들어 있어서, 둘째 줄부터 인용 표시를 붙여 새 구역으로 보이지 않게 한다.
	// 구역마다 제목, 안내, 실은 줄, 싣지 못한 줄 수와 더 보는 법을 적는다
	private static String write(String header, String warning, List<BriefSectionDto> sections, int[] shown) {
		StringBuilder text = new StringBuilder(header);
		if (warning != null) {
			text.append("\n\n").append(warning);
		}
		for (int i = 0; i < sections.size(); i++) {
			BriefSectionDto section = sections.get(i);
			text.append("\n\n## ").append(section.heading());
			if (section.total() == 0) {
				text.append("\n없음.");
				continue;
			}
			if (shown[i] > 0 && section.note() != null) {
				text.append("\n").append(section.note());
			}
			for (String entry : section.entries().subList(0, shown[i])) {
				text.append("\n").append(Inputs.quoted(entry));
			}
			if (shown[i] < section.total()) {
				text.append("\n남은 ").append(section.total() - shown[i]).append("건은 싣지 못했다.");
				String hint = (shown[i] == 0 && section.emptyHint() != null) ? section.emptyHint() : section.cutHint();
				if (hint != null) {
					text.append(" ").append(hint);
				}
			}
		}
		return text.toString();
	}

	private static int length(String text) {
		return text.codePointCount(0, text.length());
	}

}
