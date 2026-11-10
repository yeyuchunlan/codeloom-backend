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
 * 权限校验拦截器：基于 Spring AOP 实现的「注解式鉴权」
 *
 * <p>【它解决什么问题】
 * 后端接口经常要判断「当前调用者有没有资格调这个接口」，例如：
 * <ul>
 *   <li>普通查询接口：登录了就能访问；</li>
 *   <li>删除用户等危险接口：必须是管理员（admin）才能访问。</li>
 * </ul>
 * 如果不做拦截，就得在每个 Controller 方法里重复写一遍「取当前用户 → 判断角色 → 不满足就抛错」，
 * 既啰嗦又容易漏写。于是把这段公共逻辑抽到「拦截器」里，配合 @AuthCheck 注解使用：
 * 只要方法上标了 @AuthCheck(mustRole = "admin")，Spring 就会在执行该方法前后自动跑一遍
 * 下面 doInterceptor() 的校验逻辑，业务方法本身完全不用关心权限。
 *
 * <p>【类上两个注解的含义】
 * <ul>
 *   <li>@Aspect：声明这是一个「切面」类，即 AOP（面向切面编程）中存放公共逻辑的地方；</li>
 *   <li>@Component：把这个类交给 Spring 容器管理。少了它，Spring 不会创建这个 Bean，切面也就不会生效。</li>
 * </ul>
 *
 * <p>【用法示例】
 * <pre>
 *   &#064;PostMapping("/delete")
 *   &#064;AuthCheck(mustRole = "admin")   // 只有管理员能调，普通用户会被拦下并返回「无权限」
 *   public BaseResponse&lt;Boolean&gt; deleteUser(&#064;RequestBody DeleteRequest request) { ... }
 * </pre>
 *
 * <p>【当前权限模型与扩展方向】
 * 目前系统只有两种角色：user（普通用户）和 admin（管理员），见 {@link UserRoleEnum}，
 * 所以下面的判断只做了「要求管理员却不是管理员」这一种特判。
 * 如果后续角色变多且存在高低层级（如 user &lt; vip &lt; admin），
 * 就需要改成「角色等级比较」或直接接入 Spring Security / Sa-Token 等成熟框架，而不是继续往这里堆 if。
 *
 * @author yeyuchunlan
 */
@Aspect
@Component
public class AuthInterceptor {

    /**
     * 用户服务：本类只用它来「根据 request 获取当前登录用户」。
     * {@code @Resource} 是依赖注入，由 Spring 自动把 UserServiceImpl 的实例赋值进来，不需要自己 new。
     */
    @Resource
    private UserService userService;

    /**
     * 执行拦截：对带 @AuthCheck 注解的方法做权限校验。
     *
     * <p>【@Around 是什么】
     * 「环绕通知」= 在目标方法执行的<b>前</b>和<b>后</b>都能插入我们自己的代码。
     * 表达式 {@code @annotation(authCheck)} 表示：拦截所有标注了 {@link AuthCheck} 注解的方法，
     * 并把方法上的那个注解对象绑定到下面同名的 {@code authCheck} 参数上，
     * 这样我们才能读出注解里写的配置值（如 mustRole = "admin"）。
     *
     * <p>【为什么返回值是 Object】
     * 被拦截的方法可能返回任意类型（BaseResponse、boolean……），
     * 校验通过后要把「目标方法的执行结果」原样返回给调用方，所以这里只能用 Object 兜住。
     *
     * <p>【为什么 throws Throwable】
     * {@code joinPoint.proceed()} 才真正执行目标方法，目标方法可能抛出任何异常，需要原样往外传，
     * 最终由全局异常处理器 {@code GlobalExceptionHandler} 统一包装成友好的错误响应。
     *
     * @param joinPoint 切入点，可以理解成「被拦截的那个方法」的替身：既能拿它的参数，也能调用它
     * @param authCheck 目标方法上的 @AuthCheck 注解实例，用来读取注解里配置的角色要求
     * @return 校验通过时，返回目标方法自己的返回值
     * @throws Throwable 校验不通过时抛出 {@link BusinessException}（无权限）；或目标方法自身抛出的异常
     */
    @Around("@annotation(authCheck)")
    public Object doInterceptor(ProceedingJoinPoint joinPoint, AuthCheck authCheck) throws Throwable {
        // codegen-html-system-prompt.txt. 取出注解上配置的角色要求字符串。
        //    AuthCheck#mustRole 的默认值是空字符串 ""，即「标了注解但没指定角色」= 只要求登录，不限制角色。
        String mustRole = authCheck.mustRole();
        // codegen-multi-file-system-prompt.txt. 拿到本次 HTTP 请求的 request 对象。
        //    切面方法不是 Controller，参数里天生没有 request，所以绕一圈去「请求上下文」里取：
        //    RequestContextHolder 由 Spring 为每个请求维护（底层是 ThreadLocal，同一请求线程内随时可取），
        //    它返回的是父类型 RequestAttributes，必须强转成 ServletRequestAttributes 才能拿到 HttpServletRequest。
        RequestAttributes requestAttributes = RequestContextHolder.currentRequestAttributes();
        HttpServletRequest request = ((ServletRequestAttributes) requestAttributes).getRequest();
        // 3. 获取当前登录用户（内部先从 Session 取登录态，再回查数据库确认用户仍然存在）。
        //    注意：用户若根本没登录，getLoginUser() 会直接抛出「未登录」异常，流程走不到下面的角色判断，
        //    所以「必须登录」这一条是被它顺带兜住的，本方法不需要再重复判断。
        User loginUser = userService.getLoginUser(request);
        // 4. 把角色字符串转成枚举，既方便比较，也顺带校验「注解里写的角色是不是合法值」。
        //    UserRoleEnum#getEnumByValue 对空字符串或不存在的值统一返回 null，
        //    因此这里可以用 null 来表示「本方法没有配置具体角色要求」。
        UserRoleEnum mustRoleEnum = UserRoleEnum.getEnumByValue(mustRole);
        // 5. 【分支一】没有角色要求 → 不做限制，直接放行。
        //    proceed() 的意思是「继续执行被拦截的原方法」；不调用它，原方法就不会执行，等于请求被拦死了。
        if (mustRoleEnum == null) {
            return joinPoint.proceed();
        }
        // 能走到这里，说明该方法明确要求某个角色，必须继续核查。
        // 6. 取当前登录用户实际具有的角色，同样转成枚举。
        UserRoleEnum userRoleEnum = UserRoleEnum.getEnumByValue(loginUser.getUserRole());
        // 7. 【分支二】用户角色为空或是非法值（例如数据库脏数据把 userRole 写成了 "xxx"）→ 视为无权限，拒绝。
        if (userRoleEnum == null) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR);
        }
        // 8. 【分支三】要求 admin 但当前用户不是 admin → 拒绝。
        //    目前只有 user / admin 两级，所以只需特判「要求管理员」这一种情况：
        //    当 mustRole 配置为 "user" 时，任何已登录用户（user 或 admin）都能通过。
        if (UserRoleEnum.ADMIN.equals(mustRoleEnum) && !UserRoleEnum.ADMIN.equals(userRoleEnum)) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR);
        }
        // 9. 权限校验全部通过，放行业务方法执行，并把它的返回值原样交回给调用方。
        return joinPoint.proceed();
    }
}
