package garlic.skillsuggest.dto;

/** 저장소의 상태. isPrivate는 공개 저장소가 아님이다. license는 SPDX 키나 이름이고 없으면 null이다. pushedAt은 밀리초다. */
public record RepoInfo(int stars, boolean fork, boolean archived, boolean isPrivate, long pushedAt, String license, String defaultBranch) {
}
