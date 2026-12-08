package garlic.brief.dto;

import java.util.List;

public record BriefSectionDto(String heading, String note, List<String> entries, int total, String cutHint, String emptyHint,
		int keep) {

	public static BriefSectionDto fixed(String heading, String note, List<String> entries) {
		return new BriefSectionDto(heading, note, entries, entries.size(), null, null, 0);
	}

	public static BriefSectionDto cuttable(String heading, String note, List<String> entries, int total, String cutHint) {
		return new BriefSectionDto(heading, note, entries, total, cutHint, null, 0);
	}

	public static BriefSectionDto cuttable(String heading, String note, List<String> entries, int total, String cutHint,
			String emptyHint, int keep) {
		return new BriefSectionDto(heading, note, entries, total, cutHint, emptyHint, keep);
	}

	public boolean canCut() {
		return this.cutHint != null;
	}

}
