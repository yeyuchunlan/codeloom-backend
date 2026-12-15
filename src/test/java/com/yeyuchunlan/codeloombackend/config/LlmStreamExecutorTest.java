package com.yeyuchunlan.codeloombackend.config;

import com.sun.net.httpserver.HttpServer;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskExecutionAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 流式模型复用共享虚拟线程执行器：每个模型实例不再遗留默认执行器的平台线程。
 */
class LlmStreamExecutorTest {

    private static final String SSE_BODY = """
            data: {"id":"1","object":"chat.completion.chunk","created":1,"model":"test","choices":[{"index":0,"delta":{"role":"assistant","content":"hi"},"finish_reason":null}]}

            data: {"id":"1","object":"chat.completion.chunk","created":1,"model":"test","choices":[{"index":0,"delta":{},"finish_reason":"stop"}]}

            data: [DONE]

            """;

    @Test
    void streamingDoesNotCreateDefaultExecutorThreads() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] body = SSE_BODY.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream output = exchange.getResponseBody()) {
                output.write(body);
            }
        });
        server.start();
        try {
            StreamingChatModelConfig config = new StreamingChatModelConfig();
            config.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
            config.setApiKey("test");
            config.setModelName("test");
            config.setTimeout(Duration.ofSeconds(10));

            long before = defaultExecutorThreadCount();
            int calls = 5;
            for (int i = 0; i < calls; i++) {
                // 每次新建模型，等价于线上每轮新建 prototype 实例
                chatOnce(config.streamingChatModelPrototype());
            }

            assertEquals(before, defaultExecutorThreadCount(),
                    "流式模型不应再创建默认 ThreadPoolTaskExecutor 平台线程");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void keepsSpringBootApplicationTaskExecutor() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(TaskExecutionAutoConfiguration.class))
                .withUserConfiguration(StreamingChatModelConfig.class, ReasoningStreamingChatModelConfig.class)
                .run(context -> assertTrue(context.containsBean("applicationTaskExecutor"),
                        "流式执行器不应注册为 Bean，否则 MVC 异步会退回默认执行器"));
    }

    private void chatOnce(StreamingChatModel model) throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> error = new AtomicReference<>();
        model.chat(ChatRequest.builder().messages(UserMessage.from("hi")).build(),
                new StreamingChatResponseHandler() {
                    @Override
                    public void onCompleteResponse(ChatResponse completeResponse) {
                        done.countDown();
                    }

                    @Override
                    public void onError(Throwable t) {
                        error.set(t);
                        done.countDown();
                    }
                });
        assertTrue(done.await(15, TimeUnit.SECONDS), "流式调用超时");
        assertNull(error.get(), "流式调用失败: " + error.get());
    }

    private long defaultExecutorThreadCount() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> thread.isAlive()
                        && thread.getName().startsWith("ThreadPoolTaskExecutor-"))
                .count();
    }
}
