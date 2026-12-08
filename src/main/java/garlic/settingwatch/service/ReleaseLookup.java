package garlic.settingwatch.service;

/** 저장소의 최신 릴리스 또는 태그. 호출 한도면 {@link GithubRateLimit} 을 던진다. */
public interface ReleaseLookup {

	RemoteRelease latest(String owner, String repo);

}
