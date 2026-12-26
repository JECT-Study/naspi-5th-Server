package kr.ject.naspi.websocket.application;

/**
 * 웹소켓 발행 전용 스레드 풀의 빈 이름. 주기 발행({@link TopicScheduler})과 이벤트 리스너의 비동기 발행
 * ({@code @Async(TopicPublishExecutor.BEAN_NAME)})이 함께 쓴다.
 */
public final class TopicPublishExecutor {

    /** 웹소켓 발행 스레드 풀 빈 이름 ({@code WebSocketConfig#topicTaskScheduler}). */
    public static final String BEAN_NAME = "topicTaskScheduler";

    private TopicPublishExecutor() {
    }
}
