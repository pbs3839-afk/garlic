package garlic.login.dto;

public record SessionLookupDto(State state, SignedIn signedIn) {

	public enum State {

		MISSING, UNKNOWN, ENDED, LIVE

	}

}
