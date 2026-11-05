package com.yeyuchunlan.codeloombackend.aop;

import com.yeyuchunlan.codeloombackend.annotation.AuthCheck;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.service.UserService;
import org.aspectj.lang.ProceedingJoinPoint;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * AuthInterceptor 纯单元测试。
 *
 * <p>切面方法本身不依赖 Spring 容器：把 {@link ProceedingJoinPoint}、{@link AuthCheck}、
 * {@link UserService} 都替换成 mock，再手动往 {@link RequestContextHolder} 里放一个 request，
 * 就能覆盖「未登录 / 无角色要求 / 角色不匹配 / 放行」这些分支。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("AuthInterceptor 权限校验")
class AuthInterceptorTest {

    @Mock
    private UserService userService;

    @Mock
    private ProceedingJoinPoint joinPoint;

    @Mock
    private AuthCheck authCheck;

    private AuthInterceptor authInterceptor;

    @BeforeEach
    void setUp() {
        authInterceptor = new AuthInterceptor();
        ReflectionTestUtils.setField(authInterceptor, "userService", userService);
        // doInterceptor 内部通过 RequestContextHolder 取当前请求，纯单测里手动放一个
        RequestContextHolder.setRequestAttributes(
                new ServletRequestAttributes(new MockHttpServletRequest()));
    }

    @AfterEach
    void tearDown() {
        // ThreadLocal 必须清理，否则会影响同一线程里的其他测试
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("未配置角色要求：登录后直接放行")
    void allowsWhenNoRoleRequired() throws Throwable {
        given(authCheck.mustRole()).willReturn("");
        given(userService.getLoginUser(any())).willReturn(user("user"));
        given(joinPoint.proceed()).willReturn("ok");

        Object result = authInterceptor.doInterceptor(joinPoint, authCheck);

        assertThat(result).isEqualTo("ok");
        verify(joinPoint).proceed();
    }

    @Test
    @DisplayName("只要求登录：即使没配置角色，未登录也要被拦下")
    void rejectsWhenNotLoggedIn() throws Throwable {
        given(userService.getLoginUser(any()))
                .willThrow(new BusinessException(ErrorCode.NOT_LOGIN_ERROR));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> authInterceptor.doInterceptor(joinPoint, authCheck));

        assertThat(ex.getCode()).isEqualTo(ErrorCode.NOT_LOGIN_ERROR.getCode());
        verify(joinPoint, never()).proceed();
    }

    @Test
    @DisplayName("要求 admin：admin 用户放行")
    void allowsAdminWhenAdminRequired() throws Throwable {
        given(authCheck.mustRole()).willReturn("admin");
        given(userService.getLoginUser(any())).willReturn(user("admin"));
        given(joinPoint.proceed()).willReturn("ok");

        assertThat(authInterceptor.doInterceptor(joinPoint, authCheck)).isEqualTo("ok");
        verify(joinPoint).proceed();
    }

    @Test
    @DisplayName("要求 admin：普通用户被拒绝")
    void rejectsNormalUserWhenAdminRequired() throws Throwable {
        given(authCheck.mustRole()).willReturn("admin");
        given(userService.getLoginUser(any())).willReturn(user("user"));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> authInterceptor.doInterceptor(joinPoint, authCheck));

        assertThat(ex.getCode()).isEqualTo(ErrorCode.NO_AUTH_ERROR.getCode());
        verify(joinPoint, never()).proceed();
    }

    @Test
    @DisplayName("要求 admin：用户角色为空或非法值时视为无权限")
    void rejectsInvalidUserRoleWhenAdminRequired() throws Throwable {
        given(authCheck.mustRole()).willReturn("admin");
        given(userService.getLoginUser(any())).willReturn(user(null));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> authInterceptor.doInterceptor(joinPoint, authCheck));

        assertThat(ex.getCode()).isEqualTo(ErrorCode.NO_AUTH_ERROR.getCode());
        verify(joinPoint, never()).proceed();
    }

    @Test
    @DisplayName("只要求 user：任何已登录角色都可以通过")
    void allowsAnyLoggedInRoleWhenUserRequired() throws Throwable {
        given(authCheck.mustRole()).willReturn("user");
        given(userService.getLoginUser(any())).willReturn(user("admin"));
        given(joinPoint.proceed()).willReturn("ok");

        assertThat(authInterceptor.doInterceptor(joinPoint, authCheck)).isEqualTo("ok");
        verify(joinPoint).proceed();
    }

    private static User user(String role) {
        return User.builder().id(1L).userAccount("alice").userRole(role).build();
    }
}
