package com.ttuk.notification;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.stream.StreamMessageListenerContainer;
import org.springframework.data.redis.stream.StreamMessageListenerContainer.StreamMessageListenerContainerOptions;
import org.springframework.data.redis.stream.StreamMessageListenerContainer.StreamReadRequest;
import org.springframework.data.redis.stream.Subscription;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;

// 알림 Stream을 컨슈머 그룹으로 계속 읽어 NotificationStreamListener에 넘긴다.
// 테스트에서는 꺼 둔다(켜 두면 등록 API를 쓰는 테스트마다 알림 행이 생겨 정리 순서가 깨진다).
@Slf4j
@Configuration(proxyBeanMethods = false)
@ConditionalOnBooleanProperty(name = "ttuk.notification.worker.enabled", matchIfMissing = true)
public class NotificationWorkerConfig {

    // spring.data.redis.timeout(500ms)보다 짧아야 한다. 기다리는 읽기(XREADGROUP BLOCK)도 그 시간이 지나면 끊긴다.
    static final Duration POLL_TIMEOUT = Duration.ofMillis(300);
    private static final int BATCH_SIZE = 10;
    private static final Duration RETRY_DELAY = Duration.ofSeconds(1);

    @Bean
    StreamMessageListenerContainer<String, MapRecord<String, String, String>> notificationStreamContainer(
            RedisConnectionFactory connectionFactory, NotificationStreamGroup streamGroup) {
        // 시작할 때 Redis가 잠깐 꺼져 있어도 서버는 뜨게 한다.
        // 그룹을 못 만들었으면 읽기가 NOGROUP으로 실패하고, 그때 handleReadError가 다시 만든다.
        try {
            streamGroup.createIfAbsent();
        } catch (RuntimeException e) {
            log.warn("시작 시 알림 컨슈머 그룹 생성 실패: 읽기에서 NOGROUP이 나면 다시 만듦", e);
        }

        SimpleAsyncTaskExecutor executor = new SimpleAsyncTaskExecutor("notification-worker-");
        executor.setVirtualThreads(true);

        StreamMessageListenerContainerOptions<String, MapRecord<String, String, String>> options =
                StreamMessageListenerContainerOptions.builder()
                        .pollTimeout(POLL_TIMEOUT)
                        .batchSize(BATCH_SIZE)
                        .executor(executor)
                        .build();
        return StreamMessageListenerContainer.create(connectionFactory, options);
    }

    // 기본값은 예외 한 번에 구독을 멈춘다(cancelOnError가 항상 true). 멈추지 않게 하고, 오류는 아래에서 처리한다.
    @Bean
    Subscription notificationStreamSubscription(
            StreamMessageListenerContainer<String, MapRecord<String, String, String>> container,
            NotificationStreamListener listener,
            NotificationStreamGroup streamGroup) {
        StreamReadRequest<String> request = StreamReadRequest
                .builder(StreamOffset.create(NotificationStreamRepository.STREAM_KEY, ReadOffset.lastConsumed()))
                .consumer(Consumer.from(NotificationStreamGroup.GROUP, consumerName()))
                .autoAcknowledge(false)
                .cancelOnError(e -> false)
                .errorHandler(e -> {
                    // 서버를 끌 때는 컨테이너가 먼저 멈춘 뒤 Redis 연결이 닫힌다. 그 사이에 난 오류는 무시한다.
                    if (!container.isRunning()) {
                        return;
                    }
                    handleReadError(e, streamGroup);
                })
                .build();
        return container.register(request, listener);
    }

    // 그룹이 사라졌으면(누가 Stream 키를 지움) 다시 만든다. 그 밖의 읽기 실패는 1초 쉬고 다시 읽는다.
    private static void handleReadError(Throwable e, NotificationStreamGroup streamGroup) {
        if (NotificationStreamGroup.isNoGroup(e)) {
            log.warn("알림 컨슈머 그룹이 없어 다시 만듦");
            try {
                streamGroup.createIfAbsent();
                return;
            } catch (RuntimeException createFailure) {
                log.warn("알림 컨슈머 그룹 다시 만들기 실패", createFailure);
            }
        } else {
            log.warn("알림 Stream 읽기 실패: {}초 뒤 다시 읽음", RETRY_DELAY.toSeconds(), e);
        }

        try {
            Thread.sleep(RETRY_DELAY);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    // 같은 서버는 재시작해도 같은 이름이라, 그룹에 죽은 컨슈머가 쌓이지 않는다.
    // 다시 처리(NotificationPendingReclaimer)도 이 이름으로 메시지를 가져온다.
    static String consumerName() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (UnknownHostException e) {
            return "notification-worker";
        }
    }

}