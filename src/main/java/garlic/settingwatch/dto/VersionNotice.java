package garlic.settingwatch.dto;

/** 더 새 버전이 있는 세팅 하나. 문자열은 앞의 v 를 뗀 표시형이다. */
public record VersionNotice(long itemId, String pinned, String latest, String notesUrl) {
}
