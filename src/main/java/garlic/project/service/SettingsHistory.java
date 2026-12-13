package garlic.project.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import garlic.project.dto.ProjectChangeResponse;
import garlic.project.dto.ProjectHistoryDto;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class SettingsHistory {

	static final int MAX = 100;

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final Map<String, List<String[]>> FLAGS = Map.of(
			"role", List.of(new String[] { "for_all", "모두에게 보임" }, new String[] { "active", "사용" },
					new String[] { "suggest_skills", "스킬 추천" }),
			"kind", List.of(new String[] { "needs_approval", "사람 승인 필요" }, new String[] { "needs_reason", "이유 필요" },
					new String[] { "is_setting", "AI 세팅" }, new String[] { "active", "사용" }));

	private SettingsHistory() {
	}

	static List<ProjectChangeResponse> lines(List<ProjectHistoryDto> changes, long createdAt) {
		Map<String, JsonNode> before = new HashMap<>();
		List<ProjectChangeResponse> lines = new ArrayList<>();
		for (ProjectHistoryDto change : changes) {
			String target = change.target() + "/" + change.key();
			JsonNode now = JSON.readTree(change.snapshot());
			JsonNode old = before.put(target, now);
			if (old == null && change.changedAt() <= createdAt) {
				continue;
			}
			String what = describe(change.target(), change.key(), old, now);
			if (what != null) {
				lines.add(new ProjectChangeResponse(change.changedAt(), change.changedBy(), what));
			}
		}
		Collections.reverse(lines);
		return List.copyOf(lines.subList(0, Math.min(MAX, lines.size())));
	}

	static String describe(String target, String key, JsonNode old, JsonNode now) {
		String label = text(now, "label");
		if ("project".equals(target) && now.has("repos")) {
			return "저장소와 파트 경로 바꿈";
		}
		if ("project".equals(target) && "#webhook".equals(key)) {
			return on(now, "on") ? "GitHub 웹훅 비밀값 새로 만듦" : "GitHub 웹훅 끔";
		}
		if ("project".equals(target) && now.has("closed")) {
			return on(now, "closed") ? "프로젝트 닫음" : "프로젝트 되살림";
		}
		if ("project".equals(target)) {
			return "프로젝트 이름 바꿈: \"" + text(now, "before") + "\" → \"" + label + "\"";
		}
		String what = "role".equals(target) ? "파트" : "분류";
		if (old == null) {
			return what + " 더함: \"" + label + "\"(" + key + ")";
		}
		List<String> parts = new ArrayList<>();
		if (!text(old, "label").equals(label)) {
			parts.add("이름 \"" + text(old, "label") + "\" → \"" + label + "\"");
		}
		for (String[] flag : FLAGS.getOrDefault(target, List.of())) {
			boolean was = on(old, flag[0]);
			boolean is = on(now, flag[0]);
			if (was != is) {
				parts.add(flag[1] + (is ? " 켜짐" : " 꺼짐"));
			}
		}
		if (parts.isEmpty()) {
			return null;
		}
		return what + " \"" + label + "\"(" + key + "): " + String.join(", ", parts);
	}

	private static String text(JsonNode node, String field) {
		JsonNode value = node.get(field);
		return value == null || value.isNull() ? "" : value.asString();
	}

	private static boolean on(JsonNode node, String field) {
		JsonNode value = node.get(field);
		return value != null && value.asInt() == 1;
	}

}
