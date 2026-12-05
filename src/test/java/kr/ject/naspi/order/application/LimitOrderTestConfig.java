package kr.ject.naspi.order.application;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

/**
 * 다른 모듈의 테스트가 지정가 주문 접수({@link LimitOrderService})와 열린 주문 조회({@link OrderQueryService})를
 * 실제 빈으로 쓸 때 필요한 빈 묶음. 접수 경로의 package-private 협력 객체를 {@link OrderClosingTestConfig}로 함께
 * 들인다. 이 설정을 쓰는 테스트는 {@code MemberService}를 목으로 대체하거나 실제 빈을 따로 가져와야 한다.
 */
@TestConfiguration
@Import({LimitOrderService.class, OrderQueryService.class, OrderClosingTestConfig.class})
public class LimitOrderTestConfig {
}
