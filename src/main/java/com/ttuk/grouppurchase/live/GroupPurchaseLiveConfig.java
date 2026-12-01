package com.ttuk.grouppurchase.live;

import com.ttuk.grouppurchase.redis.GroupPurchaseRedisKeys;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

@Configuration(proxyBeanMethods = false)
public class GroupPurchaseLiveConfig {

    @Bean
    RedisMessageListenerContainer groupPurchaseLiveListenerContainer(RedisConnectionFactory connectionFactory,
                                                                     GroupPurchaseLiveSubscriber subscriber){

        SimpleAsyncTaskExecutor executor = new SimpleAsyncTaskExecutor("group-purchase-live-");
        executor.setVirtualThreads(true);
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.setTaskExecutor(executor);
        container.addMessageListener(subscriber, ChannelTopic.of(GroupPurchaseRedisKeys.EVENTS_CHANNEL));
        return container;

    }

}
