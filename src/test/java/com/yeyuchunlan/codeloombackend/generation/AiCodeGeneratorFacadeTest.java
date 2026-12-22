package com.yeyuchunlan.codeloombackend.generation;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.generation.api.AiCodeGeneratorService;
import com.yeyuchunlan.codeloombackend.generation.factory.AiCodeGeneratorServiceFactory;
import com.yeyuchunlan.codeloombackend.generation.session.AppGenerationRegistry;
import com.yeyuchunlan.codeloombackend.generation.tool.ToolSessionGuard;
import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.ChatResponseMetadata;
import dev.langchain4j.model.chat.response.PartialResponse;
import dev.langchain4j.model.chat.response.PartialResponseContext;
import dev.langchain4j.model.chat.response.PartialThinking;
import dev.langchain4j.model.chat.response.PartialThinkingContext;
import dev.langchain4j.model.chat.response.PartialToolCall;
import dev.langchain4j.model.chat.response.PartialToolCallContext;
import dev.langchain4j.model.chat.response.StreamingHandle;
import dev.langchain4j.service.TokenStream;
import dev.langchain4j.service.tool.BeforeToolExecution;
import dev.langchain4j.service.tool.ToolExecution;
import dev.langchain4j.model.output.TokenUsage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiCodeGeneratorFacadeTest {

    private static final long APP_ID = 99L;
    private static final String TURN_ID = "turn-1";

    private AiCodeGeneratorFacade facade;
    private AiCodeGeneratorServiceFactory factory;
    private AppGenerationRegistry registry;
    private ToolSessionGuard guard;
    private AiCodeGeneratorService service;
    private TokenStream tokenStream;

    private final AtomicReference<BiConsumer<PartialResponse, PartialResponseContext>> onPartialResponse = new AtomicReference<>();
    private final AtomicReference<BiConsumer<PartialThinking, PartialThinkingContext>> onPartialThinking = new AtomicReference<>();
    private final AtomicReference<BiConsumer<PartialToolCall, PartialToolCallContext>> onPartialToolCall = new AtomicReference<>();
    private final AtomicReference<Consumer<BeforeToolExecution>> beforeTool = new AtomicReference<>();
    private final AtomicReference<Consumer<ToolExecution>> onToolExecuted = new AtomicReference<>();
    private final AtomicReference<Consumer<ChatResponse>> onIntermediate = new AtomicReference<>();
    private final AtomicReference<Consumer<ChatResponse>> onComplete = new AtomicReference<>();
    private final AtomicReference<Consumer<Throwable>> onError = new AtomicReference<>();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        facade = new AiCodeGeneratorFacade();
        factory = mock(AiCodeGeneratorServiceFactory.class);
        registry = mock(AppGenerationRegistry.class);
        guard = mock(ToolSessionGuard.class);
        service = mock(AiCodeGeneratorService.class);
        tokenStream = mock(TokenStream.class);
        ReflectionTestUtils.setField(facade, "aiCodeGeneratorServiceFactory", factory);
        ReflectionTestUtils.setField(facade, "appGenerationRegistry", registry);
        ReflectionTestUtils.setField(facade, "toolSessionGuard", guard);

        when(factory.getAiCodeGeneratorService(APP_ID, CodeGenTypeEnum.HTML)).thenReturn(service);
        when(service.generateHtmlCodeStream("html:99", "hi")).thenReturn(tokenStream);
        when(registry.registerTerminator(eq(TURN_ID), any(Runnable.class))).thenReturn(true);
        when(registry.registerHandle(eq(TURN_ID), any(StreamingHandle.class))).thenReturn(true);
        when(tokenStream.onPartialResponseWithContext(any())).thenAnswer(invocation -> {
            onPartialResponse.set(invocation.getArgument(0));
            return tokenStream;
        });
        when(tokenStream.onPartialThinkingWithContext(any())).thenAnswer(invocation -> {
            onPartialThinking.set(invocation.getArgument(0));
            return tokenStream;
        });
        when(tokenStream.onPartialToolCallWithContext(any())).thenAnswer(invocation -> {
            onPartialToolCall.set(invocation.getArgument(0));
            return tokenStream;
        });
        when(tokenStream.beforeToolExecution(any())).thenAnswer(invocation -> {
            beforeTool.set(invocation.getArgument(0));
            return tokenStream;
        });
        when(tokenStream.onToolExecuted(any())).thenAnswer(invocation -> {
            onToolExecuted.set(invocation.getArgument(0));
            return tokenStream;
        });
        when(tokenStream.onIntermediateResponse(any())).thenAnswer(invocation -> {
            onIntermediate.set(invocation.getArgument(0));
            return tokenStream;
        });
        when(tokenStream.onCompleteResponse(any())).thenAnswer(invocation -> {
            onComplete.set(invocation.getArgument(0));
            return tokenStream;
        });
        when(tokenStream.onError(any())).thenAnswer(invocation -> {
            onError.set(invocation.getArgument(0));
            return tokenStream;
        });
    }

    private static StreamingHandle handle() {
        return mock(StreamingHandle.class);
    }

    private static ToolExecutionRequest request(String id, String name, String arguments) {
        return ToolExecutionRequest.builder().id(id).name(name).arguments(arguments).build();
    }

    @Test
    void 生成类型为空_抛业务异常() {
        assertThatThrownBy(() -> facade.generateAndSaveCodeStream("hi", null, APP_ID, TURN_ID))
                .isInstanceOf(BusinessException.class)
                .hasMessage("生成类型为空")
                .extracting("code").isEqualTo(ErrorCode.SYSTEM_ERROR.getCode());
    }

    @Test
    void 按生成类型分发并重置付费工具轮次计数() {
        for (CodeGenTypeEnum type : CodeGenTypeEnum.values()) {
            AiCodeGeneratorService typeService = mock(AiCodeGeneratorService.class);
            when(factory.getAiCodeGeneratorService(APP_ID, type)).thenReturn(typeService);
            String memoryId = type.getValue() + ":" + APP_ID;
            switch (type) {
                case HTML -> when(typeService.generateHtmlCodeStream(memoryId, "hi")).thenReturn(tokenStream);
                case MULTI_FILE -> when(typeService.generateMultiFileCodeStream(memoryId, "hi")).thenReturn(tokenStream);
                case VUE_PROJECT -> when(typeService.generateVueProjectCodeStream(memoryId, "hi")).thenReturn(tokenStream);
            }

            Flux<String> flux = facade.generateAndSaveCodeStream("hi", type, APP_ID, TURN_ID);

            assertThat(flux).isNotNull();
            verify(guard).resetRoundCounters(memoryId);
            switch (type) {
                case HTML -> verify(typeService).generateHtmlCodeStream(memoryId, "hi");
                case MULTI_FILE -> verify(typeService).generateMultiFileCodeStream(memoryId, "hi");
                case VUE_PROJECT -> verify(typeService).generateVueProjectCodeStream(memoryId, "hi");
            }
        }
    }

    @Test
    void 流事件_响应与思考与工具请求与工具执行与最终文本转换() {
        Flux<String> flux = facade.generateAndSaveCodeStream("hi", CodeGenTypeEnum.HTML, APP_ID, TURN_ID);
        List<String> out = new ArrayList<>();
        AtomicReference<Throwable> error = new AtomicReference<>();
        Disposable disposable = flux.subscribe(out::add, error::set);
        verify(tokenStream).start();

        StreamingHandle handle = handle();
        onPartialResponse.get().accept(new PartialResponse("hello"), new PartialResponseContext(handle));
        onPartialThinking.get().accept(new PartialThinking("think"), new PartialThinkingContext(handle));
        ToolExecutionRequest req = request("c1", "readFile", "{\"relativeFilePath\":\"a.txt\"}");
        BeforeToolExecution beforeExecution = mock(BeforeToolExecution.class);
        when(beforeExecution.request()).thenReturn(req);
        beforeTool.get().accept(beforeExecution);
        ToolExecution toolExecution = mock(ToolExecution.class);
        when(toolExecution.request()).thenReturn(req);
        when(toolExecution.result()).thenReturn("file content");
        onToolExecuted.get().accept(toolExecution);
        onComplete.get().accept(ChatResponse.builder()
                .aiMessage(AiMessage.builder().text("final").thinking("fthink").build()).build());

        assertThat(error.get()).isNull();
        assertThat(out).hasSize(6);
        assertThat(JSONUtil.parseObj(out.get(0)).getStr("type")).isEqualTo("ai_response");
        assertThat(JSONUtil.parseObj(out.get(0)).getStr("data")).isEqualTo("hello");
        assertThat(JSONUtil.parseObj(out.get(1)).getStr("type")).isEqualTo("thinking");
        assertThat(JSONUtil.parseObj(out.get(1)).getStr("data")).isEqualTo("think");
        assertThat(JSONUtil.parseObj(out.get(2)).getStr("type")).isEqualTo("tool_request");
        assertThat(JSONUtil.parseObj(out.get(2)).getStr("id")).isEqualTo("c1");
        assertThat(JSONUtil.parseObj(out.get(2)).getStr("name")).isEqualTo("readFile");
        assertThat(JSONUtil.parseObj(out.get(3)).getStr("type")).isEqualTo("tool_executed");
        assertThat(JSONUtil.parseObj(out.get(3)).getStr("result")).isEqualTo("file content");
        assertThat(JSONUtil.parseObj(out.get(4)).getStr("type")).isEqualTo("final_text");
        assertThat(JSONUtil.parseObj(out.get(4)).getStr("text")).isEqualTo("final");
        assertThat(JSONUtil.parseObj(out.get(4)).getStr("thinking")).isEqualTo("fthink");
        JSONObject usage = JSONUtil.parseObj(out.get(5));
        assertThat(usage.getStr("type")).isEqualTo("turn_usage");
        assertThat(usage.getInt("modelCallCount")).isEqualTo(1);
        disposable.dispose();
    }

    @Test
    void 流事件_写文件参数增量解码为file_stream消息() {
        Flux<String> flux = facade.generateAndSaveCodeStream("hi", CodeGenTypeEnum.HTML, APP_ID, TURN_ID);
        List<String> out = new ArrayList<>();
        flux.subscribe(out::add);
        StreamingHandle handle = handle();

        PartialToolCall part1 = PartialToolCall.builder().id("w1").name("writeFile")
                .partialArguments("{\"relativeFilePath\":\"src/a.txt\",\"content\":\"he").build();
        PartialToolCall part2 = PartialToolCall.builder().id("w1").name("writeFile")
                .partialArguments("llo\"}").build();
        onPartialToolCall.get().accept(part1, new PartialToolCallContext(handle));
        onPartialToolCall.get().accept(part2, new PartialToolCallContext(handle));

        assertThat(out).hasSizeGreaterThanOrEqualTo(2);
        JSONObject first = JSONUtil.parseObj(out.get(0));
        assertThat(first.getStr("type")).isEqualTo("file_stream");
        assertThat(first.getStr("id")).isEqualTo("w1");
        assertThat(first.getStr("path")).isEqualTo("src/a.txt");
        StringBuilder data = new StringBuilder();
        for (String chunk : out) {
            JSONObject json = JSONUtil.parseObj(chunk);
            if ("file_stream".equals(json.getStr("type"))) {
                data.append(json.getStr("data"));
            }
        }
        assertThat(data.toString()).isEqualTo("hello");
    }

    @Test
    void 流事件_非写文件工具调用与无ID增量_不输出file_stream() {
        Flux<String> flux = facade.generateAndSaveCodeStream("hi", CodeGenTypeEnum.HTML, APP_ID, TURN_ID);
        List<String> out = new ArrayList<>();
        flux.subscribe(out::add);
        StreamingHandle handle = handle();

        onPartialToolCall.get().accept(PartialToolCall.builder().id("e1").name("editFile")
                .partialArguments("{}").build(), new PartialToolCallContext(handle));
        onPartialToolCall.get().accept(PartialToolCall.builder().id(null).name("writeFile")
                .partialArguments("{}").build(), new PartialToolCallContext(handle));

        assertThat(out).isEmpty();
    }

    @Test
    void 流事件_中间响应输出tool_round消息() {
        Flux<String> flux = facade.generateAndSaveCodeStream("hi", CodeGenTypeEnum.HTML, APP_ID, TURN_ID);
        List<String> out = new ArrayList<>();
        flux.subscribe(out::add);

        onIntermediate.get().accept(ChatResponse.builder()
                .aiMessage(AiMessage.builder()
                        .text("轮文本")
                        .thinking("轮思考")
                        .toolExecutionRequests(List.of(request("c1", "readFile", "{}")))
                        .build())
                .build());

        assertThat(out).hasSize(1);
        JSONObject json = JSONUtil.parseObj(out.get(0));
        assertThat(json.getStr("type")).isEqualTo("tool_round");
        assertThat(json.getStr("text")).isEqualTo("轮文本");
        assertThat(json.getStr("thinking")).isEqualTo("轮思考");
        assertThat(json.getJSONArray("toolCalls")).hasSize(1);
        assertThat(json.getJSONArray("toolCalls").getJSONObject(0).getStr("id")).isEqualTo("c1");
    }

    @Test
    void 流事件_中间响应缺少AI消息_不输出且不抛错() {
        Flux<String> flux = facade.generateAndSaveCodeStream("hi", CodeGenTypeEnum.HTML, APP_ID, TURN_ID);
        List<String> out = new ArrayList<>();
        AtomicReference<Throwable> error = new AtomicReference<>();
        flux.subscribe(out::add, error::set);

        ChatResponse emptyResponse = mock(ChatResponse.class);
        when(emptyResponse.aiMessage()).thenReturn(null);
        onIntermediate.get().accept(emptyResponse);
        onComplete.get().accept(emptyResponse);

        assertThat(out).hasSize(1);
        JSONObject usage = JSONUtil.parseObj(out.get(0));
        assertThat(usage.getStr("type")).isEqualTo("turn_usage");
        assertThat(usage.get("inputTokens")).isNull();
        assertThat(usage.getLong("modelCallCount")).isEqualTo(1L);
        assertThat(error.get()).isNull();
    }

    @Test
    void 流事件_错误回调传播错误() {
        Flux<String> flux = facade.generateAndSaveCodeStream("hi", CodeGenTypeEnum.HTML, APP_ID, TURN_ID);
        List<String> out = new ArrayList<>();
        AtomicReference<Throwable> error = new AtomicReference<>();
        flux.subscribe(out::add, error::set);

        onError.get().accept(new RuntimeException("model down"));

        assertThat(error.get()).isInstanceOf(RuntimeException.class).hasMessage("model down");
    }

    @Test
    void 最终用量_使用框架累计值不重复累加中间轮() {
        Flux<String> flux = facade.generateAndSaveCodeStream("hi", CodeGenTypeEnum.HTML, APP_ID, TURN_ID);
        List<String> out = new ArrayList<>();
        flux.subscribe(out::add);

        onIntermediate.get().accept(ChatResponse.builder()
                .aiMessage(AiMessage.builder()
                        .toolExecutionRequests(List.of(request("c1", "readFile", "{}")))
                        .build())
                .metadata(ChatResponseMetadata.builder()
                        .modelName("deepseek-chat")
                        .tokenUsage(new TokenUsage(10, 2, 12))
                        .build())
                .build());
        onComplete.get().accept(ChatResponse.builder()
                .aiMessage(AiMessage.from("最终"))
                .metadata(ChatResponseMetadata.builder()
                        .modelName("deepseek-chat")
                        .tokenUsage(new TokenUsage(30, 8, 38))
                        .build())
                .build());

        JSONObject usage = out.stream().map(JSONUtil::parseObj)
                .filter(json -> "turn_usage".equals(json.getStr("type")))
                .findFirst().orElseThrow();
        assertThat(usage.getLong("inputTokens")).isEqualTo(30L);
        assertThat(usage.getLong("outputTokens")).isEqualTo(8L);
        assertThat(usage.getLong("totalTokens")).isEqualTo(38L);
        assertThat(usage.getInt("modelCallCount")).isEqualTo(2);
        assertThat(usage.getStr("modelName")).isEqualTo("deepseek-chat");
    }

    @Test
    void 最终用量_提供商未返回用量时保留空值() {
        Flux<String> flux = facade.generateAndSaveCodeStream("hi", CodeGenTypeEnum.HTML, APP_ID, TURN_ID);
        List<String> out = new ArrayList<>();
        flux.subscribe(out::add);

        onComplete.get().accept(ChatResponse.builder().aiMessage(AiMessage.from("最终")).build());

        JSONObject usage = out.stream().map(JSONUtil::parseObj)
                .filter(json -> "turn_usage".equals(json.getStr("type")))
                .findFirst().orElseThrow();
        assertThat(usage.get("inputTokens")).isNull();
        assertThat(usage.get("outputTokens")).isNull();
        assertThat(usage.get("totalTokens")).isNull();
    }

    @Test
    void 已取消轮次_不发起订阅直接完成() {
        when(registry.registerTerminator(eq(TURN_ID), any(Runnable.class))).thenReturn(false);

        List<String> out = facade.generateAndSaveCodeStream("hi", CodeGenTypeEnum.HTML, APP_ID, TURN_ID)
                .collectList().block();

        assertThat(out).isEmpty();
        verify(tokenStream, never()).start();
        verify(tokenStream, never()).onPartialResponseWithContext(any());
    }

    @Test
    void 流句柄绑定失败_取消句柄且不输出消息() {
        when(registry.registerHandle(eq(TURN_ID), any(StreamingHandle.class))).thenReturn(false);
        Flux<String> flux = facade.generateAndSaveCodeStream("hi", CodeGenTypeEnum.HTML, APP_ID, TURN_ID);
        List<String> out = new ArrayList<>();
        flux.subscribe(out::add);
        StreamingHandle handle = handle();

        onPartialResponse.get().accept(new PartialResponse("x"), new PartialResponseContext(handle));

        assertThat(out).isEmpty();
        verify(handle).cancel();
    }

    @Test
    void 流句柄绑定_登记当前轮次句柄() {
        Flux<String> flux = facade.generateAndSaveCodeStream("hi", CodeGenTypeEnum.HTML, APP_ID, TURN_ID);
        flux.subscribe(out -> { });
        StreamingHandle handle = handle();

        onPartialResponse.get().accept(new PartialResponse("x"), new PartialResponseContext(handle));

        ArgumentCaptor<StreamingHandle> captor = ArgumentCaptor.forClass(StreamingHandle.class);
        verify(registry).registerHandle(eq(TURN_ID), captor.capture());
        assertThat(captor.getValue()).isSameAs(handle);
    }
}
