package garlic.agentlogin.service;

import java.io.IOException;
import java.net.URI;

/** 프로그램 정보 문서를 읽어 오는 것. 시험에서는 가짜로 바꾼다. */
public interface CimdFetcher {

	String fetch(URI uri) throws IOException;

}
