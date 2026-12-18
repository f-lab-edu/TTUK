package com.ttuk.grouppurchase.live;

import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

@Component
@RequiredArgsConstructor
public class GroupPurchaseLiveHeartbeat {

    private final GroupPurchaseLiveEmitters emitters;

    @Scheduled(fixedRate =  30, timeUnit = TimeUnit.SECONDS)
    public void sendHeartbeat(){
        emitters.sendHeartbeat();
    }

}
