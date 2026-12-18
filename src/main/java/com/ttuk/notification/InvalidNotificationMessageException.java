package com.ttuk.notification;


// 다시 처리해도 절대 성공할 수 없는 메시지(payload가 깨졌거나 필요한 값이 없음).
// 워커는 이 예외면 다시 시도하지 않고 ERROR 로그를 남긴 뒤 처리 완료(ACK)로 넘긴다.
public class InvalidNotificationMessageException extends RuntimeException{

    public InvalidNotificationMessageException(String message) {
        super(message);
    }

    public InvalidNotificationMessageException(String message, Throwable cause) {
        super(message, cause);
    }

}
