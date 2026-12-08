package garlic.common;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.support.SQLErrorCodeSQLExceptionTranslator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

/**
 * JPA로 저장할 때 나는 DB 오류를 JdbcClient 때와 같은 예외로 바꾼다(결정 #31).
 *
 * <p>Hibernate는 유니크 인덱스에 걸린 저장을 넓은 DataIntegrityViolationException으로 넘긴다. 화면 주소와 도구는 같은 값이 이미
 * 있을 때 DuplicateKeyException을 잡아 409와 이유를 돌려준다. MySQL의 오류 번호(1062 등)로 예외를 고르게 해서 그 처리가 그대로 듣게
 * 한다.
 */
@Configuration(proxyBeanMethods = false)
public class JpaErrors {

	@Bean
	static BeanPostProcessor mysqlErrorCodesForJpa() {
		return new BeanPostProcessor() {

			@Override
			public Object postProcessAfterInitialization(Object bean, String name) {
				if (bean instanceof HibernateJpaVendorAdapter adapter) {
					adapter.getJpaDialect().setJdbcExceptionTranslator(new SQLErrorCodeSQLExceptionTranslator("MySQL"));
				}
				return bean;
			}

		};
	}

}
