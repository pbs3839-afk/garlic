package garlic.agentlogin.service;

import java.io.IOException;
import java.net.URI;

public interface CimdFetcher {

	String fetch(URI uri) throws IOException;

}
