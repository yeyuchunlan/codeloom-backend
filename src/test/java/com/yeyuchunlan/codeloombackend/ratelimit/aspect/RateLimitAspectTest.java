package com.yeyuchunlan.codeloombackend.ratelimit.aspect;

import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.ratelimit.annotation.RateLimit;
import com.yeyuchunlan.codeloombackend.ratelimit.enums.RateLimitType;
import com.yeyuchunlan.codeloombackend.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.redisson.api.RRateLimiter;
import org.redisson.api.RateIntervalUnit;
import org.redisson.api.RateType;
import org.redisson.api.RedissonClient;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.lang.reflect.Method;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RateLimitAspectTest {

    private RateLimitAspect aspect;
    private RedissonClient redissonClient;
    private RRateLimiter limiter;
    private UserService userService;
    private MockHttpServletRequest request;

    @BeforeEach
    void setUp() {
        aspect = new RateLimitAspect();
        redissonClient = mock(RedissonClient.class);
        limiter = mock(RRateLimiter.class);
        userService = mock(UserService.class);
        ReflectionTestUtils.setField(aspect, "redissonClient", redissonClient);
        ReflectionTestUtils.setField(aspect, "userService", userService);
        when(redissonClient.getRateLimiter(anyString())).thenReturn(limiter);
        when(limiter.tryAcquire(1)).thenReturn(true);
        request = new MockHttpServletRequest();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @RateLimit(key = "k", limitType = RateLimitType.API, rate = 10, rateInterval = 1)
    void apiEndpoint() {
    }

    @RateLimit(limitType = RateLimitType.API)
    void apiNoKey() {
    }

    @RateLimit(key = "user:login", limitType = RateLimitType.USER, rate = 5, rateInterval = 60, message = "太频繁")
    void userEndpoint() {
    }

    @RateLimit(key = "ip", limitType = RateLimitType.IP, rate = 10, rateInterval = 1)
    void ipEndpoint() {
    }

    private JoinPoint joinPointFor(String methodName) throws NoSuchMethodException {
        Method method = getClass().getDeclaredMethod(methodName);
        MethodSignature signature = mock(MethodSignature.class);
        when(signature.getMethod()).thenReturn(method);
        JoinPoint point = mock(JoinPoint.class);
        when(point.getSignature()).thenReturn(signature);
        return point;
    }

    private RateLimit annotation(String methodName) throws NoSuchMethodException {
        return getClass().getDeclaredMethod(methodName).getAnnotation(RateLimit.class);
    }

    @Test
    void API类型_生成接口key并配置与消耗令牌() throws Exception {
        String method = "apiEndpoint";
        aspect.doBefore(joinPointFor(method), annotation(method));

        String expectedKey = "rate_limit:k:api:RateLimitAspectTest.apiEndpoint";
        verify(redissonClient).getRateLimiter(expectedKey);
        verify(limiter).expire(Duration.ofHours(1));
        verify(limiter).trySetRate(RateType.OVERALL, 10, 1, RateIntervalUnit.SECONDS);
        verify(limiter).tryAcquire(1);
    }

    @Test
    void API类型_未配置key_不追加空段() throws Exception {
        String method = "apiNoKey";
        aspect.doBefore(joinPointFor(method), annotation(method));

        verify(redissonClient).getRateLimiter("rate_limit:api:RateLimitAspectTest.apiNoKey");
    }

    @Test
    void USER类型_已登录_按用户ID生成key() throws Exception {
        String method = "userEndpoint";
        when(userService.getLoginUser(request)).thenReturn(User.builder().id(7L).build());

        aspect.doBefore(joinPointFor(method), annotation(method));

        verify(redissonClient).getRateLimiter("rate_limit:user:login:user:7");
        verify(limiter).trySetRate(RateType.OVERALL, 5, 60, RateIntervalUnit.SECONDS);
    }

    @Test
    void USER类型_未登录_降级为IP限流() throws Exception {
        String method = "userEndpoint";
        when(userService.getLoginUser(request)).thenThrow(new BusinessException(ErrorCode.NOT_LOGIN_ERROR));
        request.addHeader("X-Real-IP", "1.2.3.4");

        aspect.doBefore(joinPointFor(method), annotation(method));

        verify(redissonClient).getRateLimiter("rate_limit:user:login:ip:1.2.3.4");
    }

    @Test
    void USER类型_无请求上下文_降级为unknownIP() throws Exception {
        String method = "userEndpoint";
        RequestContextHolder.resetRequestAttributes();

        aspect.doBefore(joinPointFor(method), annotation(method));

        verify(redissonClient).getRateLimiter("rate_limit:user:login:ip:unknown");
    }

    @Test
    void IP类型_优先使用XRealIP() throws Exception {
        String method = "ipEndpoint";
        request.addHeader("X-Real-IP", "1.2.3.4");
        request.addHeader("X-Forwarded-For", "9.9.9.9");

        aspect.doBefore(joinPointFor(method), annotation(method));

        verify(redissonClient).getRateLimiter("rate_limit:ip:ip:1.2.3.4");
    }

    @Test
    void IP类型_无XRealIP_取XForwardedFor最后一段() throws Exception {
        String method = "ipEndpoint";
        request.addHeader("X-Forwarded-For", "1.1.1.1, 2.2.2.2, 3.3.3.3");

        aspect.doBefore(joinPointFor(method), annotation(method));

        verify(redissonClient).getRateLimiter("rate_limit:ip:ip:3.3.3.3");
    }

    @Test
    void IP类型_无代理头_使用remoteAddr() throws Exception {
        String method = "ipEndpoint";
        request.setRemoteAddr("10.0.0.1");

        aspect.doBefore(joinPointFor(method), annotation(method));

        verify(redissonClient).getRateLimiter("rate_limit:ip:ip:10.0.0.1");
    }

    @Test
    void IP类型_代理头为unknown_继续回退() throws Exception {
        String method = "ipEndpoint";
        request.addHeader("X-Real-IP", "unknown");
        request.addHeader("X-Forwarded-For", "5.5.5.5, unknown");
        request.setRemoteAddr("10.0.0.2");

        aspect.doBefore(joinPointFor(method), annotation(method));

        verify(redissonClient).getRateLimiter("rate_limit:ip:ip:10.0.0.2");

        RequestContextHolder.resetRequestAttributes();
        request = new MockHttpServletRequest();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        request.addHeader("X-Forwarded-For", "unknown");
        request.setRemoteAddr("10.0.0.3");

        aspect.doBefore(joinPointFor(method), annotation(method));

        verify(redissonClient).getRateLimiter("rate_limit:ip:ip:10.0.0.3");
    }

    @Test
    void 令牌不足_抛出限流异常并携带注解消息() throws Exception {
        String method = "userEndpoint";
        when(userService.getLoginUser(request)).thenReturn(User.builder().id(7L).build());
        when(limiter.tryAcquire(1)).thenReturn(false);

        assertThatThrownBy(() -> aspect.doBefore(joinPointFor(method), annotation(method)))
                .isInstanceOf(BusinessException.class)
                .hasMessage("太频繁")
                .extracting("code").isEqualTo(ErrorCode.TOO_MANY_REQUEST.getCode());
    }

    @Test
    void 限流器未获取到_异常向上抛出() throws Exception {
        String method = "apiEndpoint";
        when(redissonClient.getRateLimiter(anyString())).thenReturn(null);

        assertThatThrownBy(() -> aspect.doBefore(joinPointFor(method), annotation(method)))
                .isInstanceOf(NullPointerException.class);
        verify(limiter, never()).tryAcquire(1);
    }
}
