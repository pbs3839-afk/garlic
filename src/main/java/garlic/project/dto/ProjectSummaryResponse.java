package garlic.project.dto;

public record ProjectSummaryResponse(String key, String label, String spaceId, String myRole, boolean closed) {

	public static String id(Long value) {
		return (value == null) ? null : Long.toString(value);
	}

}
