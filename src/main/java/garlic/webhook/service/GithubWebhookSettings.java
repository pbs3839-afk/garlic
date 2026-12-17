package garlic.webhook.service;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.HexFormat;

import garlic.login.dto.SignedIn;
import garlic.member.repository.SeatRepository;
import garlic.project.repository.ProjectRepository;
import garlic.webhook.dto.GithubWebhookResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 주인이 설정 화면에서 GitHub 웹훅 비밀값을 보고, 새로 만들고, 끈다. */
@Service
public class GithubWebhookSettings {

	private static final Logger log = LoggerFactory.getLogger(GithubWebhookSettings.class);

	private static final SecureRandom RANDOM = new SecureRandom();

	private final SeatRepository people;

	private final ProjectRepository projects;

	private final TransactionTemplate transaction;

	private final Clock clock;

	public GithubWebhookSettings(SeatRepository people, ProjectRepository projects, TransactionTemplate transaction,
			Clock clock) {
		this.people = people;
		this.projects = projects;
		this.transaction = transaction;
		this.clock = clock;
	}

	/** GitHub 저장소 설정의 Payload URL에 넣을 주소. */
	public static String url(String origin, String key) {
		return origin + "/hooks/github/" + key;
	}

	/**
	 * 웹훅 주소와 지금 비밀값을 보여 준다. 꺼져 있으면 비밀값은 null이다.
	 *
	 * @throws garlic.common.ApiError 자리가 없을 때 NOT_FOUND, 주인이 아닐 때 OWNER_ONLY
	 */
	public GithubWebhookResponse show(SignedIn me, String key, String origin) {
		// 비밀값은 주인만 본다
		this.people.requireSeat(key, me).requireOwner();
		return new GithubWebhookResponse(url(origin, key), this.projects.webhookSecret(key).orElse(null));
	}

	/** 새 비밀값을 만든다. 앞의 값은 바로 쓸 수 없게 된다. */
	public GithubWebhookResponse renew(SignedIn me, String key, String origin) {
		// 32바이트 난수를 16진수 64자로 쓴다
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		String secret = HexFormat.of().formatHex(bytes);
		write(me, key, secret);
		log.info("GitHub 웹훅 비밀값 새로 만듦: 프로젝트={} 바꾼 사람={}", key, me.userId());
		return new GithubWebhookResponse(url(origin, key), secret);
	}

	/** 비밀값을 지워 웹훅을 끈다. 그 뒤로 오는 웹훅은 UNKNOWN으로 답한다. */
	public GithubWebhookResponse off(SignedIn me, String key, String origin) {
		write(me, key, null);
		log.info("GitHub 웹훅 끔: 프로젝트={} 바꾼 사람={}", key, me.userId());
		return new GithubWebhookResponse(url(origin, key), null);
	}

	// 프로젝트 줄을 잠근 뒤 주인인지 다시 보고 비밀값을 바꾼다. 같은 순간에 주인이 바뀌어도 넘긴 사람이 쓰지 못한다
	private void write(SignedIn me, String key, String secret) {
		this.transaction.executeWithoutResult(tx -> {
			this.people.lockProject(key);
			String owner = this.people.requireSeat(key, me).requireOwner().name();
			this.projects.setWebhookSecret(key, secret, owner, this.clock.millis());
		});
	}

}
