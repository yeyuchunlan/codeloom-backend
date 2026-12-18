package com.yeyuchunlan.codeloombackend.generation.stream;

import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.VirtualThreadTaskExecutor;

/**
 * LLM 流式请求共用的虚拟线程执行器。
 * <p>
 * 不注册为 Spring Bean：任何 Executor Bean 都会关闭 Spring Boot 的 applicationTaskExecutor 自动配置，
 * 导致 MVC 异步/SSE 退回每任务新建平台线程。
 */
public final class LlmStreamExecutor {

    public static final AsyncTaskExecutor INSTANCE = new VirtualThreadTaskExecutor("llm-stream-");

    private LlmStreamExecutor() {
    }
}
