package com.yeyuchunlan.codeloombackend.aop;

import com.yeyuchunlan.codeloombackend.annotation.AuthCheck;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.enums.UserRoleEnum;
import com.yeyuchunlan.codeloombackend.service.UserService;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
/**
 * 权限校验切面：拦截标注 {@link AuthCheck} 的方法，校验当前登录用户的角色。
 * 系统只有 user / admin 两种角色，见 {@link UserRoleEnum}。
 *
 * @author yeyuchunlan
 */
@Aspect
@Component
public class AuthInterceptor {

    /**
     * 用于根据 request 获取当前登录用户。
     */
    @Resource
    private UserService userService;

    /**
     * 对标注 @AuthCheck 的方法做权限校验，通过后执行原方法。
     *
     * @param joinPoint 切入点
     * @param authCheck 目标方法上的 @AuthCheck 注解
     * @return 原方法的返回值
     * @throws Throwable 无权限时抛出 {@link BusinessException}，或原方法自身抛出的异常
     */
    @Around("@annotation(authCheck)")
    public Object doInterceptor(ProceedingJoinPoint joinPoint, AuthCheck authCheck) throws Throwable {
        // mustRole 默认为空字符串，即标了注解但未指定角色时只要求登录
        String mustRole = authCheck.mustRole();
        RequestAttributes requestAttributes = RequestContextHolder.currentRequestAttributes();
        HttpServletRequest request = ((ServletRequestAttributes) requestAttributes).getRequest();
        // 未登录时 getLoginUser 会直接抛出未登录异常，因此无需重复判断登录
        User loginUser = userService.getLoginUser(request);
        // 空字符串或非法角色值都会返回 null，用 null 表示未配置角色要求
        UserRoleEnum mustRoleEnum = UserRoleEnum.getEnumByValue(mustRole);
        if (mustRoleEnum == null) {
            return joinPoint.proceed();
        }
        UserRoleEnum userRoleEnum = UserRoleEnum.getEnumByValue(loginUser.getUserRole());
        if (userRoleEnum == null) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR);
        }
        // 当前仅区分两种角色，只需限制 admin；要求 user 时任何已登录用户都能通过
        if (UserRoleEnum.ADMIN.equals(mustRoleEnum) && !UserRoleEnum.ADMIN.equals(userRoleEnum)) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR);
        }
        return joinPoint.proceed();
    }
}
