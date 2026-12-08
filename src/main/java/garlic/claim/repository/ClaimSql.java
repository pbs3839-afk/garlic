package garlic.claim.repository;

public final class ClaimSql {

	public static final String LOCK_PROJECT = "SELECT `key` FROM projects WHERE `key` = ? FOR UPDATE";

	public static final String SWEEP_EXPIRED = "UPDATE work_claims SET status = 'released', released_by = 'system', "
			+ "release_reason = 'expired', released_at = ? WHERE project = ? AND status = 'active' AND expires_at <= ?";

	private ClaimSql() {
	}

}
