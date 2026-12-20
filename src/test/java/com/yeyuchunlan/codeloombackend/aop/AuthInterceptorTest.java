package com.yeyuchunlan.codeloombackend.aop;

import com.yeyuchunlan.codeloombackend.annotation.AuthCheck;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.enums.UserRoleEnum;
import com.yeyuchunlan.codeloombackend.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthInterceptorTest {

    private AuthInterceptor interceptor;
    private UserService userService;
    private ProceedingJoinPoint joinPoint;
    private AuthCheck authCheck;
    private HttpServletRequest request;

    @BeforeEach
    void setUp() throws Throwable {
        interceptor = new AuthInterceptor();
        userService = mock(UserService.class);
        ReflectionTestUtils.setField(interceptor, "userService", userService);
        joinPoint = mock(ProceedingJoinPoint.class);
        authCheck = mock(AuthCheck.class);
        when(joinPoint.proceed()).thenReturn("ok");
        request = new MockHttpServletRequest();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    private void loginAs(String role) {
        when(userService.getLoginUser(request)).thenReturn(User.builder().id(1L).userRole(role).build());
    }

    @Test
    void 未配置角色要求_已登录用户直接放行() throws Throwable {
        when(authCheck.mustRole()).thenReturn("");
        loginAs(UserRoleEnum.USER.getValue());

        Object result = interceptor.doInterceptor(joinPoint, authCheck);

        assertThat(result).isEqualTo("ok");
        verify(joinPoint).proceed();
    }

    @Test
    void 要求管理员_管理员放行() throws Throwable {
        when(authCheck.mustRole()).thenReturn("admin");
        loginAs(UserRoleEnum.ADMIN.getValue());

        assertThat(interceptor.doInterceptor(joinPoint, authCheck)).isEqualTo("ok");
        verify(joinPoint).proceed();
    }

    @Test
    void 要求管理员_普通用户被拒绝() throws Throwable {
        when(authCheck.mustRole()).thenReturn("admin");
        loginAs(UserRoleEnum.USER.getValue());

        assertThatThrownBy(() -> interceptor.doInterceptor(joinPoint, authCheck))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.NO_AUTH_ERROR.getCode());
        verify(joinPoint, never()).proceed();
    }

    @Test
    void 用户角色非法_被拒绝() throws Throwable {
        when(authCheck.mustRole()).thenReturn("admin");
        loginAs("guest");

        assertThatThrownBy(() -> interceptor.doInterceptor(joinPoint, authCheck))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.NO_AUTH_ERROR.getCode());
        verify(joinPoint, never()).proceed();
    }

    @Test
    void 要求普通用户_普通用户与管理员都放行() throws Throwable {
        when(authCheck.mustRole()).thenReturn("user");

        loginAs(UserRoleEnum.USER.getValue());
        assertThat(interceptor.doInterceptor(joinPoint, authCheck)).isEqualTo("ok");

        loginAs(UserRoleEnum.ADMIN.getValue());
        assertThat(interceptor.doInterceptor(joinPoint, authCheck)).isEqualTo("ok");
    }

    @Test
    void 非法mustRole值_视为未配置角色要求() throws Throwable {
        when(authCheck.mustRole()).thenReturn("superadmin");
        loginAs(UserRoleEnum.USER.getValue());

        assertThat(interceptor.doInterceptor(joinPoint, authCheck)).isEqualTo("ok");
        verify(joinPoint).proceed();
    }

    @Test
    void 未登录_抛出未登录异常且不执行原方法() throws Throwable {
        when(authCheck.mustRole()).thenReturn("admin");
        when(userService.getLoginUser(any())).thenThrow(new BusinessException(ErrorCode.NOT_LOGIN_ERROR));

        assertThatThrownBy(() -> interceptor.doInterceptor(joinPoint, authCheck))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.NOT_LOGIN_ERROR.getCode());
        verify(joinPoint, never()).proceed();
    }
}
