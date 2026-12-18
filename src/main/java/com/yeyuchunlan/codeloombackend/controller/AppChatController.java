package com.yeyuchunlan.codeloombackend.controller;

import cn.hutool.core.util.StrUtil;
import com.yeyuchunlan.codeloombackend.common.BaseResponse;
import com.yeyuchunlan.codeloombackend.common.ResultUtils;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.exception.ThrowUtils;
import com.yeyuchunlan.codeloombackend.model.dto.app.AppChatCancelRequest;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.ratelimit.annotation.RateLimit;
import com.yeyuchunlan.codeloombackend.ratelimit.enums.RateLimitType;
import com.yeyuchunlan.codeloombackend.service.AppChatService;
import com.yeyuchunlan.codeloombackend.service.UserService;
import com.yeyuchunlan.codeloombackend.utils.JsonUtils;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

import java.time.Duration;
import java.util.Map;

/**
 * 应用聊天生成接口。
 */
@RestController
@RequestMapping("/app")
public class AppChatController {

    @Resource
    private UserService userService;

    @Resource
    private AppChatService appChatService;

    @Resource
    private JsonUtils jsonUtils;

    /**
     * 应用聊天生成代码（流式 SSE）
     *
     * @param appId   应用 ID
     * @param message 用户消息
     * @param request 请求对象
     * @return 生成结果流
     */
    @Hidden
    @GetMapping(value = "/chat/gen/code", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @RateLimit(limitType = RateLimitType.USER, rate = 5, rateInterval = 60, message = "AI 对话请求过于频繁，请稍后再试")
    public Flux<ServerSentEvent<String>> chatToGenCode(@RequestParam Long appId,
                                                       @RequestParam String message,
                                                       HttpServletRequest request) {
        // 参数校验
        ThrowUtils.throwIf(appId == null || appId <= 0, ErrorCode.PARAMS_ERROR, "应用ID无效");
        ThrowUtils.throwIf(StrUtil.isBlank(message), ErrorCode.PARAMS_ERROR, "用户消息不能为空");
        // 获取当前登录用户
        User loginUser = userService.getLoginUser(request);
        // 调用服务生成代码（流式）
        Flux<String> contentFlux = appChatService.chatToGenCode(appId, message, loginUser);
        // 独立终止信号：内容流只订阅一次，心跳随内容流结束而结束（不得二次订阅内容流）
        Sinks.Empty<Void> terminal = Sinks.empty();
        // 转换为 ServerSentEvent 格式
        Flux<ServerSentEvent<String>> content = contentFlux
                .map(chunk -> {
                    // 将内容包装成JSON对象
                    Map<String, String> wrapper = Map.of("d", chunk);
                    String jsonData = jsonUtils.toJson(wrapper);
                    return ServerSentEvent.<String>builder()
                            .data(jsonData)
                            .build();
                })
                .doFinally(signal -> terminal.tryEmitEmpty());
        // 心跳：被动断连时下一次写入失败会被 Spring 探测并取消订阅
        Flux<ServerSentEvent<String>> heartbeats = Flux.interval(Duration.ofSeconds(15))
                .map(tick -> ServerSentEvent.<String>builder()
                        .comment("heartbeat")
                        .build())
                .takeUntilOther(terminal.asMono());
        return Flux.merge(content, heartbeats)
                // 流内错误就地收尾：发命名 business-error，避免异常抛到 MVC 异常处理器
                .onErrorResume(error -> {
                    int errorCode = ErrorCode.SYSTEM_ERROR.getCode();
                    String errorMessage = "生成失败: " + StrUtil.blankToDefault(error.getMessage(), "未知错误");
                    if (error instanceof BusinessException businessException) {
                        errorCode = businessException.getCode();
                        errorMessage = businessException.getMessage();
                    }
                    Map<String, Object> errorData = Map.of(
                            "error", true,
                            "code", errorCode,
                            "message", errorMessage
                    );
                    return Flux.just(ServerSentEvent.<String>builder()
                            .event("business-error")
                            .data(jsonUtils.toJson(errorData))
                            .build());
                })
                .concatWith(Mono.just(
                        // 发送结束事件
                        ServerSentEvent.<String>builder()
                                .event("done")
                                .data("")
                                .build()
                ));
    }

    /**
     * 停止当前应用的生成（仅本人）
     *
     * @param appChatCancelRequest 停止请求
     * @param request              请求对象
     * @return 是否确实取消了运行中的生成
     */
    @PostMapping("/chat/cancel")
    public BaseResponse<Boolean> cancelChatToGenCode(@RequestBody AppChatCancelRequest appChatCancelRequest,
                                                     HttpServletRequest request) {
        ThrowUtils.throwIf(appChatCancelRequest == null || appChatCancelRequest.getAppId() == null,
                ErrorCode.PARAMS_ERROR, "应用ID无效");
        User loginUser = userService.getLoginUser(request);
        return ResultUtils.success(appChatService.cancelGeneration(appChatCancelRequest.getAppId(), loginUser));
    }
}
