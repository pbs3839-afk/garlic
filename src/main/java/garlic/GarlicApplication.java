package garlic;

import java.time.Clock;

import garlic.project.service.OwnerCommand;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.PropertySource;

@SpringBootApplication
@PropertySource(value = "classpath:mcp-instructions.properties", encoding = "UTF-8")
public class GarlicApplication {

	public static void main(String[] args) {
		// 프로젝트와 주인을 만드는 명령은 서버를 띄우지 않고 DB에만 다녀온다.
		if (args.length > 0 && OwnerCommand.NAME.equals(args[0])) {
			System.exit(OwnerCommand.run(args, System.getenv(), System.out, System.err));
		}
		SpringApplication.run(GarlicApplication.class, args);
	}

	/** DB에 적는 시각의 출처. 시험에서 바꿔 끼울 수 있게 빈으로 둔다. */
	@Bean
	Clock clock() {
		return Clock.systemUTC();
	}

}
