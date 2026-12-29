// src/test/java/com/ttuk/notification/NotificationWorkerConfigTest.java
package com.ttuk.notification;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.stream.StreamMessageListenerContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;

// 통합 테스트는 워커를 꺼 두므로(ttuk.notification.worker.enabled=false) 시작 동작은 빈 메서드를 직접 불러 확인한다.
class NotificationWorkerConfigTest {

    @Test
    @DisplayName("시작할 때 Redis 장애로 컨슈머 그룹을 만들지 못해도 예외 없이 컨테이너를 만든다")
    void container_groupCreationFails_stillCreated() {
        NotificationStreamGroup streamGroup = mock(NotificationStreamGroup.class);
        willThrow(new RedisConnectionFailureException("Redis 연결 실패")).given(streamGroup).createIfAbsent();

        StreamMessageListenerContainer<String, MapRecord<String, String, String>> container =
                new NotificationWorkerConfig().notificationStreamContainer(mock(RedisConnectionFactory.class), streamGroup);

        then(streamGroup).should().createIfAbsent();
        assertThat(container).isNotNull();
    }

}