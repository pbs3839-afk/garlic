package garlic.login.dto;

public record SignedIn(long userId, String email, String name, String sessionHash, String csrf) {

	public static final String KEY = "garlic.signedIn";

}
