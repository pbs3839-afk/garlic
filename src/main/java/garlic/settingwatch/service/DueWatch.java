package garlic.settingwatch.service;

/** 이번에 GitHub를 부를 줄. 트랜잭션 밖에서 써도 되게 값만 복사한다. */
public record DueWatch(long itemId, String owner, String repo, String pinned) {
}
