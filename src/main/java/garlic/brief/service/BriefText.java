package garlic.brief.service;

import java.util.List;

import garlic.brief.dto.BriefSectionDto;

public final class BriefText {

	public static final int MAX = 6000;

	private BriefText() {
	}

	public static String render(String header, List<BriefSectionDto> sections) {
		int[] shown = sections.stream().mapToInt(section -> section.entries().size()).toArray();
		String text = write(header, null, sections, shown);
		boolean floors = true;
		while (length(text) > MAX) {
			int last = lastCuttable(sections, shown, floors);
			if (last < 0) {
				if (floors) {
					floors = false;
					continue;
				}
				String warning = "줄이지 않는 구역만으로 6,000자를 넘었다(" + length(text)
						+ "자). 줄이지 않고 다 실었다. 지켜야 할 것이나 살아 있는 표시가 너무 많다는 뜻이니 사람에게 알린다.";
				return write(header, warning, sections, shown);
			}
			shown[last]--;
			text = write(header, null, sections, shown);
		}
		return text;
	}

	private static int lastCuttable(List<BriefSectionDto> sections, int[] shown, boolean floors) {
		for (int i = sections.size() - 1; i >= 0; i--) {
			int floor = floors ? sections.get(i).keep() : 0;
			if (sections.get(i).canCut() && shown[i] > floor) {
				return i;
			}
		}
		return -1;
	}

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
				text.append("\n").append(entry);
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
