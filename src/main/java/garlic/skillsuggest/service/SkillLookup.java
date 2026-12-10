package garlic.skillsuggest.service;

import java.util.List;
import java.util.Optional;

import garlic.skillsuggest.dto.RepoInfo;
import garlic.skillsuggest.dto.SkillSource;

/**
 * GitHub에서 스킬을 찾는 데 쓰는 것. 호출 한도면 GithubRateLimit, 그 밖의 실패는 GithubFailure를 던진다.
 * 시험에서는 가짜로 바꾼다.
 */
public interface SkillLookup {

	/** 서버에 GitHub 토큰이 있는지. 코드 검색은 토큰이 있어야 된다. */
	boolean ready();

	/** 저장소의 언어. 많이 쓴 것부터. 읽지 못하면 빈 목록이다. */
	List<String> languages(String owner, String repo);

	/** filename:SKILL.md와 낱말로 코드 검색을 한다. 찾은 파일들. */
	List<SkillSource> search(List<String> words);

	Optional<RepoInfo> repo(String owner, String repo);

	/** 그 판(가지 이름이나 커밋)의 파일 내용. 없으면 빈 값이다. */
	Optional<String> file(SkillSource source, String ref);

	/** 가지의 지금 커밋 번호(40자). */
	Optional<String> head(String owner, String repo, String branch);

}
