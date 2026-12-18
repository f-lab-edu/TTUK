package com.ttuk.notification.live;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

// 알림 전용 Pub/Sub 구독. 워커를 끈 서버도 자기 연결에 보내야 하므로 항상 켠다.
@Configuration(proxyBeanMethods = false)
public class NotificationLiveConfig {

    @Bean
    RedisMessageListenerContainer notificationLiveListenerContainer(RedisConnectionFactory connectionFactory,
                                                                    NotificationLiveSubscriber subscriber) {
        SimpleAsyncTaskExecutor executor = new SimpleAsyncTaskExecutor("notification-live-");
        executor.setVirtualThreads(true);
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.setTaskExecutor(executor);
        container.addMessageListener(subscriber, ChannelTopic.of(NotificationLivePublisher.CHANNEL));
        return container;
    }
}