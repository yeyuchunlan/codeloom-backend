package com.yeyuchunlan.codeloombackend.ai.tools;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 图片工具会话护栏
 * 统计同一应用会话内的工具调用次数与连续失败次数，防止外部图片服务故障时模型无限重试
 */
@Component
public class ToolSessionGuard {

    /**
     * 会话空闲 10 分钟后计数自动过期，同一应用后续对话重新开始计数
     */
    private final Cache<String, AtomicInteger> callCounters = Caffeine.newBuilder()
            .maximumSize(10000)
            .expireAfterAccess(Duration.ofMinutes(10))
            .build();

    private final Cache<String, AtomicInteger> failureCounters = Caffeine.newBuilder()
            .maximumSize(10000)
            .expireAfterAccess(Duration.ofMinutes(10))
            .build();

    /**
     * 记录一次工具调用
     *
     * @param memoryId 会话标识（codeGenType:appId）
     * @param toolName 工具名
     * @return 本会话内第几次调用，从 1 开始
     */
    public int recordCall(String memoryId, String toolName) {
        return callCounters.get(buildKey(memoryId, toolName), key -> new AtomicInteger()).incrementAndGet();
    }

    /**
     * 记录一次失败（网络异常或结果为空）
     *
     * @return 连续失败次数
     */
    public int recordFailure(String memoryId, String toolName) {
        return failureCounters.get(buildKey(memoryId, toolName), key -> new AtomicInteger()).incrementAndGet();
    }

    /**
     * 记录一次成功，清零连续失败计数
     */
    public void recordSuccess(String memoryId, String toolName) {
        failureCounters.invalidate(buildKey(memoryId, toolName));
    }

    private String buildKey(String memoryId, String toolName) {
        return toolName + ":" + memoryId;
    }
}