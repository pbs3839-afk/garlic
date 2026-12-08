package garlic.settingwatch.service;

/** GitHub가 돌려준 태그. notesUrl 은 https://github.com 으로 시작할 때만 채운다. */
public record RemoteRelease(String tag, String notesUrl) {
}
