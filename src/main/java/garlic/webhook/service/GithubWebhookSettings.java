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

	public static String url(String origin, String key) {
		return origin + "/hooks/github/" + key;
	}

	public GithubWebhookResponse show(SignedIn me, String key, String origin) {
		this.people.requireSeat(key, me).requireOwner();
		return new GithubWebhookResponse(url(origin, key), this.projects.webhookSecret(key).orElse(null));
	}

	/** 새 비밀값을 만든다. 앞의 값은 바로 쓸 수 없게 된다. */
	public GithubWebhookResponse renew(SignedIn me, String key, String origin) {
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		String secret = HexFormat.of().formatHex(bytes);
		write(me, key, secret);
		log.info("GitHub 웹훅 비밀값 새로 만듦: 프로젝트={} 바꾼 사람={}", key, me.userId());
		return new GithubWebhookResponse(url(origin, key), secret);
	}

	public GithubWebhookResponse off(SignedIn me, String key, String origin) {
		write(me, key, null);
		log.info("GitHub 웹훅 끔: 프로젝트={} 바꾼 사람={}", key, me.userId());
		return new GithubWebhookResponse(url(origin, key), null);
	}

	private void write(SignedIn me, String key, String secret) {
		this.transaction.executeWithoutResult(tx -> {
			this.people.lockProject(key);
			String owner = this.people.requireSeat(key, me).requireOwner().name();
			this.projects.setWebhookSecret(key, secret, owner, this.clock.millis());
		});
	}

}
