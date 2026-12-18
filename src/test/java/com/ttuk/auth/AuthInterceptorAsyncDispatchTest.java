// src/test/java/com/ttuk/global/auth/AuthInterceptorAsyncDispatchTest.java
package com.ttuk.global.auth;

import com.ttuk.member.MemberRole;
import jakarta.servlet.DispatcherType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

import static org.assertj.core.api.Assertions.assertThat;

class AuthInterceptorAsyncDispatchTest {

    // SSE 연결이 타임아웃으로 끝날 때의 ASYNC 디스패치. 그 사이 세션이 만료된 상황이라 세션을 넣지 않는다.
    private static MockHttpServletRequest asyncDispatchWithoutSession() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/group-purchases/1/stream");
        request.setDispatcherType(DispatcherType.ASYNC);
        return request;
    }

    @Test
    @DisplayName("세션이 만료된 뒤의 ASYNC 디스패치는 로그인 확인을 건너뛴다")
    void loginCheck_asyncDispatch_skips() {
        boolean proceed = new LoginCheckInterceptor()
                .preHandle(asyncDispatchWithoutSession(), new MockHttpServletResponse(), new Object());

        assertThat(proceed).isTrue();
    }

    @Test
    @DisplayName("세션이 만료된 뒤의 ASYNC 디스패치는 역할이 필요한 핸들러라도 역할 확인을 건너뛴다")
    void roleCheck_asyncDispatch_skips() throws NoSuchMethodException {
        HandlerMethod sellerOnly = new HandlerMethod(
                new SellerOnlyHandler(), SellerOnlyHandler.class.getMethod("sellerOnly"));

        boolean proceed = new RoleCheckInterceptor()
                .preHandle(asyncDispatchWithoutSession(), new MockHttpServletResponse(), sellerOnly);

        assertThat(proceed).isTrue();
    }

    static class SellerOnlyHandler {

        @RequireRole(MemberRole.SELLER)
        public void sellerOnly() {
        }

    }

}