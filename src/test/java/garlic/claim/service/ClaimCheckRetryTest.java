package garlic.claim.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import garlic.auth.Caller;
import garlic.claim.dto.ClaimCheckRequest;
import garlic.claim.repository.ClaimRepository;
import org.junit.jupiter.api.Test;

import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

/** 경로 확인이 교착이나 잠금 기다림에서 지면 트랜잭션을 되돌리고 한 번만 다시 하는지 본다. */
class ClaimCheckRetryTest {

	private final ClaimRepository claims = mock(ClaimRepository.class);

	private final AtomicInteger rollbacks = new AtomicInteger();

	private final ClaimCheckService service = new ClaimCheckService(this.claims, new TransactionTemplate(
			new PlatformTransactionManager() {

				@Override
				public TransactionStatus getTransaction(TransactionDefinition definition) {
					return new SimpleTransactionStatus();
				}

				@Override
				public void commit(TransactionStatus status) {
				}

				@Override
				public void rollback(TransactionStatus status) {
					ClaimCheckRetryTest.this.rollbacks.incrementAndGet();
				}

			}), Clock.fixed(Instant.ofEpochMilli(1_000_000_000L), ZoneOffset.UTC));

	private final Caller kim = new Caller("kim", "game");

	private final ClaimCheckRequest request = new ClaimCheckRequest("src/a/b.ts", "feat/x");

	@Test
	void 교착으로_지면_한_번_다시_해서_답한다() {
		when(this.claims.covering(eq("game"), eq("src/a/b.ts"), anyLong()))
			.thenThrow(new DeadlockLoserDataAccessException("교착", null))
			.thenReturn(Optional.empty());
		when(this.claims.expiredMine(anyString(), anyString(), anyString(), anyString(), anyLong()))
			.thenReturn(Optional.empty());

		assertThat(this.service.check(this.kim, this.request).result()).isEqualTo("free");
		assertThat(this.rollbacks).hasValue(1);
		verify(this.claims, times(2)).covering(eq("game"), eq("src/a/b.ts"), anyLong());
	}

	@Test
	void 두_번_지면_더_하지_않고_오류를_넘긴다() {
		when(this.claims.covering(eq("game"), eq("src/a/b.ts"), anyLong()))
			.thenThrow(new CannotAcquireLockException("잠금 기다림 끝"));

		assertThatThrownBy(() -> this.service.check(this.kim, this.request))
			.isInstanceOf(CannotAcquireLockException.class);
		verify(this.claims, times(2)).covering(eq("game"), eq("src/a/b.ts"), anyLong());
	}

}
