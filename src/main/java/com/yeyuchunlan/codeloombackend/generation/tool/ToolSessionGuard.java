package com.yeyuchunlan.codeloombackend.generation.tool;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 工具会话护栏
 * 统计同一应用单轮对话内的工具调用次数与连续失败次数，防止外部服务故障时模型无限重试；
 * 付费工具计数每轮开始由 resetRoundCounters 重置，10 分钟空闲过期仅作兜底。
 */
@Component
public class ToolSessionGuard {

    /**
     * 计数空闲 10 分钟自动过期（轮首重置之外的兜底清理）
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

    /**
     * 轮首重置付费工具计数，使同应用的跟进修改轮能正常重新备图/查资料；
     * 10 分钟空闲过期仅作兜底
     */
    public void resetRoundCounters(String memoryId) {
        for (String toolName : new String[]{"searchImages", "searchImages:tencent", "searchWeb", "readUrl"}) {
            callCounters.invalidate(buildKey(memoryId, toolName));
            failureCounters.invalidate(buildKey(memoryId, toolName));
        }
    }

    private String buildKey(String memoryId, String toolName) {
        return toolName + ":" + memoryId;
    }
}