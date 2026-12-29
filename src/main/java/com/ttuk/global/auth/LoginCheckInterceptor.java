package com.ttuk.global.auth;

import com.ttuk.global.error.BusinessException;
import com.ttuk.global.error.ErrorCode;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class LoginCheckInterceptor implements HandlerInterceptor {

    // ASYNC 디스패치는 첫 요청에서 이미 인증을 통과한 SSE 같은 비동기 요청의 마무리라 다시 검사하지 않는다.
    // 검사하면 그 사이 세션이 만료됐을 때 이미 text/event-stream으로 열린 응답 위에서 401 예외가 난다.
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler){
        if (request.getDispatcherType() == DispatcherType.ASYNC) {
            return true;
        }

        HttpSession session = request.getSession(false);
        if(session == null || session.getAttribute(LoginMember.SESSION_KEY) == null){
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        return true;
    }

}