package com.yeyuchunlan.codeloombackend.generation.stream;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.generation.config.MemoryProperties;
import com.yeyuchunlan.codeloombackend.generation.message.AiResponseMessage;
import com.yeyuchunlan.codeloombackend.generation.message.FileStreamMessage;
import com.yeyuchunlan.codeloombackend.generation.message.FinalTextMessage;
import com.yeyuchunlan.codeloombackend.generation.message.ThinkingMessage;
import com.yeyuchunlan.codeloombackend.generation.message.ToolExecutedMessage;
import com.yeyuchunlan.codeloombackend.generation.message.ToolRequestMessage;
import com.yeyuchunlan.codeloombackend.generation.message.ToolRoundMessage;
import com.yeyuchunlan.codeloombackend.generation.message.TurnUsageMessage;
import com.yeyuchunlan.codeloombackend.generation.session.AppGenerationRegistry;
import com.yeyuchunlan.codeloombackend.generation.tool.EditFileTool;
import com.yeyuchunlan.codeloombackend.generation.tool.FileDeleteTool;
import com.yeyuchunlan.codeloombackend.generation.tool.FileReadTool;
import com.yeyuchunlan.codeloombackend.generation.tool.FileWriteTool;
import com.yeyuchunlan.codeloombackend.generation.tool.ToolManager;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.service.ChatEventLogService;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JsonMessageStreamHandlerTest {

    private JsonMessageStreamHandler handler;
    private ToolManager toolManager;
    private TurnFlushService turnFlushService;
    private ChatEventLogService eventService;
    private AppGenerationRegistry registry;
    private ChatMemoryStore store;
    private User loginUser;

    @BeforeEach
    void setUp() {
        handler = new JsonMessageStreamHandler();
        toolManager = mock(ToolManager.class);
        turnFlushService = mock(TurnFlushService.class);
        eventService = mock(ChatEventLogService.class);
        registry = new AppGenerationRegistry();
        store = mock(ChatMemoryStore.class);
        MemoryProperties properties = new MemoryProperties();
        properties.setKeepEvents(123);
        loginUser = User.builder().id(7L).build();

        ReflectionTestUtils.setField(handler, "toolManager", toolManager);
        ReflectionTestUtils.setField(handler, "turnFlushService", turnFlushService);
        ReflectionTestUtils.setField(handler, "chatEventLogService", eventService);
        ReflectionTestUtils.setField(handler, "memoryProperties", properties);
        ReflectionTestUtils.setField(handler, "appGenerationRegistry", registry);
        ReflectionTestUtils.setField(handler, "redisChatMemoryStore", store);
        registry.begin(10L, "turn-1");
    }

    private Flux<String> handle(Flux<String> flux, AtomicBoolean codeChanged) {
        return handler.handle(flux, 10L, "html", loginUser, "turn-1", "用户消息", codeChanged);
    }

    private List<String> collect(Flux<String> flux) {
        return flux.collectList().block();
    }

    private static String aiChunk(String data) {
        return JSONUtil.toJsonStr(new AiResponseMessage(data));
    }

    private static String toolRequestChunk(String id, String name, String args) {
        ToolExecutionRequest request = ToolExecutionRequest.builder()
                .id(id).name(name).arguments(args).build();
        return JSONUtil.toJsonStr(new ToolRequestMessage(request));
    }

    private static String toolExecutedChunk(String id, String name, String args, String result) {
        return JSONUtil.createObj()
                .set("type", "tool_executed")
                .set("id", id)
                .set("name", name)
                .set("arguments", args)
                .set("result", result)
                .toString();
    }

    @Test
    void AI_RESPONSE_透传并累计展示与模型文本() {
        List<String> out = collect(handle(Flux.just(aiChunk("he"), aiChunk("llo")), new AtomicBoolean()));

        assertThat(out).containsExactly("he", "llo");
        TurnAccumulator acc = captureFlushed();
        assertThat(acc.getDisplay()).isEqualTo("hello");
        assertThat(acc.getModelText()).isEqualTo("hello");
        verify(eventService).softDeleteOlderThan(10L, 123);
    }

    @Test
    void THINKING_原样转发并累计思考() {
        String t1 = JSONUtil.toJsonStr(new ThinkingMessage("思"));
        String t2 = JSONUtil.toJsonStr(new ThinkingMessage("考"));

        List<String> out = collect(handle(Flux.just(t1, t2), new AtomicBoolean()));

        assertThat(out).containsExactly(t1, t2);
        assertThat(captureFlushed().getDisplaySegments())
                .extracting(segment -> segment.getKind(), segment -> segment.getText())
                .containsExactly(tuple("thinking", "思考"));
    }

    @Test
    void FILE_STREAM_原样转发但不进入累加器() {
        String chunk = JSONUtil.toJsonStr(new FileStreamMessage("c1", "src/App.vue", "<template>"));

        List<String> out = collect(handle(Flux.just(chunk), new AtomicBoolean()));

        assertThat(out).containsExactly(chunk);
        TurnAccumulator acc = captureFlushed();
        assertThat(acc.getDisplay()).isEmpty();
        assertThat(acc.getModelText()).isEmpty();
        assertThat(acc.getDisplaySegments()).isEmpty();
    }

    @Test
    void TOOL_ROUND与FINAL_TEXT_内部消息不转发但写入累加器() {
        AiMessage aiMessage = AiMessage.builder()
                .text("轮文本")
                .thinking("轮思考")
                .toolExecutionRequests(List.of(ToolExecutionRequest.builder()
                        .id("c1").name("readFile").arguments("{}").build()))
                .build();
        String roundChunk = JSONUtil.toJsonStr(new ToolRoundMessage(aiMessage));
        String finalChunk = JSONUtil.toJsonStr(new FinalTextMessage("最终回复", "最终思考"));

        List<String> out = collect(handle(Flux.just(roundChunk, finalChunk), new AtomicBoolean()));

        assertThat(out).isEmpty();
        TurnAccumulator acc = captureFlushed();
        assertThat(acc.getRounds()).hasSize(1);
        assertThat(acc.getRounds().get(0).getRoundNo()).isEqualTo(1);
        assertThat(acc.getRounds().get(0).getText()).isEqualTo("轮文本");
        assertThat(acc.getRounds().get(0).getThinking()).isEqualTo("轮思考");
        assertThat(acc.getRounds().get(0).getToolCalls()).hasSize(1);
        assertThat(acc.getRounds().get(0).getToolCalls().get(0).getId()).isEqualTo("c1");
        assertThat(acc.getFinalText()).isEqualTo("最终回复");
        assertThat(acc.getFinalThinking()).isEqualTo("最终思考");
    }

    @Test
    void TURN_USAGE_记录提供商用量并向前端补充工具数耗时与状态() {
        String chunk = JSONUtil.toJsonStr(new TurnUsageMessage(120L, 30L, 150L, 3, "deepseek-chat"));
        List<String> out = collect(handle(Flux.just(chunk), new AtomicBoolean()));

        assertThat(out).hasSize(1);
        JSONObject json = JSONUtil.parseObj(out.get(0));
        assertThat(json.getStr("type")).isEqualTo("turn_usage");
        assertThat(json.getLong("inputTokens")).isEqualTo(120L);
        assertThat(json.getLong("outputTokens")).isEqualTo(30L);
        assertThat(json.getLong("totalTokens")).isEqualTo(150L);
        assertThat(json.getInt("modelCallCount")).isEqualTo(3);
        assertThat(json.getInt("toolCallCount")).isZero();
        assertThat(json.getStr("modelName")).isEqualTo("deepseek-chat");
        assertThat(json.getLong("durationMs")).isNotNegative();
        assertThat(json.getStr("status")).isEqualTo("success");
        TurnAccumulator acc = captureFlushed();
        assertThat(acc.getInputTokens()).isEqualTo(120L);
        assertThat(acc.getOutputTokens()).isEqualTo(30L);
        assertThat(acc.getTotalTokens()).isEqualTo(150L);
    }

    @Test
    void TURN_USAGE_缺少提供商Token时输出空值而不是零() {
        String chunk = JSONUtil.toJsonStr(new TurnUsageMessage(null, null, null, 1, null));
        List<String> out = collect(handle(Flux.just(chunk), new AtomicBoolean()));

        JSONObject json = JSONUtil.parseObj(out.get(0));
        assertThat(json.get("inputTokens")).isNull();
        assertThat(json.get("outputTokens")).isNull();
        assertThat(json.get("totalTokens")).isNull();
        assertThat(json.getInt("toolCallCount")).isZero();
    }

    @Test
    void TOOL_REQUEST_首次输出pending动作_重复ID被忽略() {
        String args = "{\"relativeFilePath\":\"a.js\",\"content\":\"你好\"}";
        String chunk = toolRequestChunk("c1", "writeFile", args);

        List<String> out = collect(handle(Flux.just(chunk, chunk), new AtomicBoolean()));

        assertThat(out).hasSize(1);
        JSONObject json = JSONUtil.parseObj(out.get(0));
        assertThat(json.getStr("type")).isEqualTo("tool_action");
        assertThat(json.getStr("id")).isEqualTo("c1");
        assertThat(json.getStr("name")).isEqualTo("writeFile");
        assertThat(json.getStr("action")).isEqualTo("write");
        assertThat(json.getStr("state")).isEqualTo("pending");
        assertThat(json.getStr("path")).isEqualTo("a.js");
        assertThat(json.getLong("size")).isEqualTo(6L);
        assertThat(json.getStr("summary")).isEqualTo("正在写入文件 a.js（6 B）");
        TurnAccumulator acc = captureFlushed();
        assertThat(acc.getDisplaySegments()).hasSize(1);
        assertThat(acc.getDisplaySegments().get(0).getId()).isEqualTo("c1");
        assertThat(acc.getDisplaySegments().get(0).getState()).isEqualTo("pending");
    }

    @Test
    void 展示时间线_文字思考与工具动作保持真实交替顺序() {
        when(toolManager.getTool("writeFile")).thenReturn(new FileWriteTool());
        String thinking = JSONUtil.toJsonStr(new ThinkingMessage("先想"));
        String args = "{\"relativeFilePath\":\"a.js\",\"content\":\"abc\"}";

        collect(handle(Flux.just(
                aiChunk("先说明"),
                thinking,
                toolRequestChunk("c1", "writeFile", args),
                toolExecutedChunk("c1", "writeFile", args, "ok"),
                aiChunk("最终说明")), new AtomicBoolean()));

        TurnAccumulator acc = captureFlushed();
        assertThat(acc.getDisplaySegments())
                .extracting(segment -> segment.getKind(), segment -> segment.getText())
                .containsExactly(
                        tuple("text", "先说明"),
                        tuple("thinking", "先想"),
                        tuple("action", null),
                        tuple("text", "最终说明"));
        assertThat(acc.getDisplaySegments().get(2).getId()).isEqualTo("c1");
        assertThat(acc.getDisplaySegments().get(2).getState()).isEqualTo("done");
        assertThat(acc.getDisplaySegments().get(2).getSummary()).isEqualTo("写入文件 a.js（3 B）");
    }

    @Test
    void TOOL_REQUEST_各类工具动作解析正确() {
        List<String> chunks = List.of(
                toolRequestChunk("1", "writeFile", "{\"relativeFilePath\":\"index.html\",\"content\":\"" + "a".repeat(2048) + "\"}"),
                toolRequestChunk("2", "editFile", "{\"relativeFilePath\":\"src/A.vue\"}"),
                toolRequestChunk("3", "deleteFile", "{\"relativeFilePath\":\"old.js\"}"),
                toolRequestChunk("4", "readFile", "{\"relativeFilePath\":\"src/A.vue\"}"),
                toolRequestChunk("5", "listFiles", "{}"),
                toolRequestChunk("6", "listFiles", "{\"relativeDirPath\":\"src\"}"),
                toolRequestChunk("7", "searchFiles", "{\"pattern\":\"foo\"}"),
                toolRequestChunk("8", "searchImages", "{\"query\":\"cat\"}"),
                toolRequestChunk("9", "searchWeb", "{\"query\":\"news\"}"),
                toolRequestChunk("10", "readUrl", "{\"url\":\"https://a.com\"}"),
                toolRequestChunk("11", "unknownTool", "{}"),
                toolRequestChunk("12", "writeFile", "{}"),
                toolRequestChunk("13", "searchFiles", "{}"),
                "{\"type\":\"tool_request\",\"id\":\"14\",\"arguments\":\"{}\"}",
                toolRequestChunk("15", "searchImages", "{bad json")
        );

        List<String> out = collect(handle(Flux.fromIterable(chunks), new AtomicBoolean()));

        assertThat(out).hasSize(15);
        List<JSONObject> actions = out.stream().map(JSONUtil::parseObj).toList();
        assertThat(actions).allSatisfy(json -> assertThat(json.getStr("type")).isEqualTo("tool_action"));
        assertThat(actions).allSatisfy(json -> assertThat(json.getStr("state")).isEqualTo("pending"));

        assertThat(actions.get(0).getStr("action")).isEqualTo("write");
        assertThat(actions.get(0).getStr("summary")).isEqualTo("正在写入文件 index.html（2.0 KB）");
        assertThat(actions.get(0).getLong("size")).isEqualTo(2048L);

        assertThat(actions.get(1).getStr("action")).isEqualTo("modify");
        assertThat(actions.get(1).getStr("summary")).isEqualTo("正在修改文件 src/A.vue");
        assertThat(actions.get(2).getStr("action")).isEqualTo("delete");
        assertThat(actions.get(2).getStr("summary")).isEqualTo("正在删除文件 old.js");
        assertThat(actions.get(3).getStr("action")).isEqualTo("read");
        assertThat(actions.get(3).getStr("summary")).isEqualTo("正在读取文件 src/A.vue");
        assertThat(actions.get(4).getStr("action")).isEqualTo("list");
        assertThat(actions.get(4).getStr("path")).isEqualTo(".");
        assertThat(actions.get(4).getStr("summary")).isEqualTo("正在列出文件 .");
        assertThat(actions.get(5).getStr("path")).isEqualTo("src");
        assertThat(actions.get(6).getStr("action")).isEqualTo("search");
        assertThat(actions.get(6).getStr("summary")).isEqualTo("正在搜索文件内容 foo");
        assertThat(actions.get(6).containsKey("path")).isFalse();
        assertThat(actions.get(7).getStr("action")).isEqualTo("image");
        assertThat(actions.get(7).getStr("summary")).isEqualTo("正在搜索图片 cat");
        assertThat(actions.get(8).getStr("action")).isEqualTo("search");
        assertThat(actions.get(8).getStr("summary")).isEqualTo("正在联网搜索 news");
        assertThat(actions.get(9).getStr("action")).isEqualTo("fetch");
        assertThat(actions.get(9).getStr("summary")).isEqualTo("正在阅读网页 https://a.com");
        assertThat(actions.get(10).getStr("action")).isEqualTo("other");
        assertThat(actions.get(10).getStr("summary")).isEqualTo("正在调用工具 unknownTool");
        assertThat(actions.get(11).getStr("action")).isEqualTo("other");
        assertThat(actions.get(11).getStr("summary")).isEqualTo("正在调用工具 writeFile");
        assertThat(actions.get(12).getStr("summary")).isEqualTo("正在搜索文件内容 -");
        assertThat(actions.get(13).getStr("action")).isEqualTo("other");
        assertThat(actions.get(13).getStr("summary")).isEqualTo("正在调用工具 unknown");
        assertThat(actions.get(14).getStr("summary")).isEqualTo("正在搜索图片 -");
    }

    @Test
    void TOOL_EXECUTED_写文件_输出done动作并累计展示结果且标记代码变化() {
        when(toolManager.getTool("writeFile")).thenReturn(new FileWriteTool());
        AtomicBoolean codeChanged = new AtomicBoolean(false);
        String chunk = toolExecutedChunk("c1", "writeFile",
                "{\"relativeFilePath\":\"a.js\",\"content\":\"abc\"}", "文件写入成功: a.js");

        List<String> out = collect(handle(Flux.just(chunk), codeChanged));

        assertThat(codeChanged.get()).isTrue();
        assertThat(out).hasSize(1);
        JSONObject json = JSONUtil.parseObj(out.get(0));
        assertThat(json.getStr("type")).isEqualTo("tool_action");
        assertThat(json.getStr("id")).isEqualTo("c1");
        assertThat(json.getStr("name")).isEqualTo("writeFile");
        assertThat(json.getStr("action")).isEqualTo("write");
        assertThat(json.getStr("state")).isEqualTo("done");
        assertThat(json.getStr("summary")).isEqualTo("写入文件 a.js（3 B）");
        assertThat(json.getStr("path")).isEqualTo("a.js");
        assertThat(json.getLong("size")).isEqualTo(3L);
        TurnAccumulator acc = captureFlushed();
        assertThat(acc.getDisplay()).contains("写入文件 a.js（3 B）");
        assertThat(acc.getResults()).hasSize(1);
        assertThat(acc.getResults().get(0).getToolCallId()).isEqualTo("c1");
        assertThat(acc.getResults().get(0).getToolName()).isEqualTo("writeFile");
        assertThat(acc.getResults().get(0).getResult()).isEqualTo("文件写入成功: a.js");
    }

    @Test
    void TOOL_EXECUTED_读取文件_不标记代码变化() {
        when(toolManager.getTool("readFile")).thenReturn(new FileReadTool());
        AtomicBoolean codeChanged = new AtomicBoolean(false);

        List<String> out = collect(handle(Flux.just(toolExecutedChunk("c1", "readFile",
                "{\"relativeFilePath\":\"a.js\"}", "内容")), codeChanged));

        assertThat(codeChanged.get()).isFalse();
        JSONObject json = JSONUtil.parseObj(out.get(0));
        assertThat(json.getStr("action")).isEqualTo("read");
        assertThat(json.getStr("summary")).isEqualTo("读取文件 a.js");
        assertThat(captureFlushed().getDisplay()).contains("读取文件 a.js");
    }

    @Test
    void TOOL_EXECUTED_编辑与删除文件_标记代码变化() {
        when(toolManager.getTool("editFile")).thenReturn(new EditFileTool());
        when(toolManager.getTool("deleteFile")).thenReturn(new FileDeleteTool());

        AtomicBoolean editChanged = new AtomicBoolean(false);
        collect(handle(Flux.just(toolExecutedChunk("c1", "editFile",
                "{\"relativeFilePath\":\"a.js\"}", "ok")), editChanged));
        assertThat(editChanged.get()).isTrue();

        registry.begin(10L, "turn-1");
        AtomicBoolean deleteChanged = new AtomicBoolean(false);
        collect(handle(Flux.just(toolExecutedChunk("c2", "deleteFile",
                "{\"relativeFilePath\":\"b.js\"}", "ok")), deleteChanged));
        assertThat(deleteChanged.get()).isTrue();
    }

    @Test
    void TOOL_EXECUTED_未知工具_使用fallback动作且不标记变化() {
        when(toolManager.getTool("unknownTool")).thenReturn(null);
        AtomicBoolean codeChanged = new AtomicBoolean(false);

        List<String> out = collect(handle(Flux.just(toolExecutedChunk("c1", "unknownTool", "{}", "r")), codeChanged));

        assertThat(codeChanged.get()).isFalse();
        JSONObject json = JSONUtil.parseObj(out.get(0));
        assertThat(json.getStr("action")).isEqualTo("other");
        assertThat(json.getStr("state")).isEqualTo("done");
        assertThat(json.getStr("summary")).isEqualTo("调用工具 unknownTool");
        assertThat(captureFlushed().getResults()).hasSize(1);
    }

    @Test
    void 未知消息类型_被过滤不转发() {
        List<String> out = collect(handle(Flux.just("{\"type\":\"weird\"}"), new AtomicBoolean()));

        assertThat(out).isEmpty();
        verify(turnFlushService).flushSuccess(any());
    }

    @Test
    void doOnComplete_落库成功_清理旧事件() {
        collect(handle(Flux.just(aiChunk("x")), new AtomicBoolean()));

        verify(turnFlushService).flushSuccess(any());
        verify(eventService).softDeleteOlderThan(10L, 123);
    }

    @Test
    void doOnComplete_落库异常_不清理旧事件且流正常完成() {
        doThrow(new RuntimeException("db fail")).when(turnFlushService).flushSuccess(any());

        List<String> out = collect(handle(Flux.just(aiChunk("x")), new AtomicBoolean()));

        assertThat(out).containsExactly("x");
        verify(eventService, never()).softDeleteOlderThan(anyLong(), anyInt());
    }

    @Test
    void doOnComplete_清理旧事件异常_流仍正常完成() {
        doThrow(new RuntimeException("clean fail")).when(eventService).softDeleteOlderThan(anyLong(), anyInt());

        List<String> out = collect(handle(Flux.just(aiChunk("x")), new AtomicBoolean()));

        assertThat(out).containsExactly("x");
        verify(turnFlushService).flushSuccess(any());
        verify(eventService).softDeleteOlderThan(10L, 123);
    }

    @Test
    void doOnError_调用失败落库并传播错误() {
        Flux<String> flux = Flux.concat(Flux.just(aiChunk("hi")), Flux.error(new RuntimeException("boom")));
        List<String> out = new ArrayList<>();
        AtomicReference<Throwable> error = new AtomicReference<>();

        handle(flux, new AtomicBoolean()).subscribe(out::add, error::set);

        assertThat(out).containsExactly("hi");
        assertThat(error.get()).isInstanceOf(RuntimeException.class).hasMessage("boom");
        ArgumentCaptor<TurnAccumulator> captor = ArgumentCaptor.forClass(TurnAccumulator.class);
        verify(turnFlushService).flushError(captor.capture(), eq("boom"));
        assertThat(captor.getValue().getDisplay()).isEqualTo("hi");
    }

    @Test
    void doOnComplete_已取消_走停止落库并追加记忆() {
        registry.requestCancel(10L);
        when(turnFlushService.flushCancelled(any())).thenReturn(true);
        when(store.getMessages(10L)).thenReturn(new ArrayList<>(List.of(AiMessage.from("历史"))));

        collect(handle(Flux.just(aiChunk("模型")), new AtomicBoolean()));

        verify(turnFlushService, never()).flushSuccess(any());
        verify(turnFlushService).flushCancelled(any());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ChatMessage>> captor = ArgumentCaptor.forClass(List.class);
        verify(store).updateMessages(eq(10L), captor.capture());
        assertThat(captor.getValue()).hasSize(2);
        assertThat(captor.getValue().get(0)).isEqualTo(AiMessage.from("历史"));
        assertThat(((AiMessage) captor.getValue().get(1)).text())
                .isEqualTo("模型\n\n" + TurnFlushService.STOPPED_MARK);
    }

    @Test
    void doOnComplete_已取消但已有最终文本_不重复写记忆() {
        registry.requestCancel(10L);
        when(turnFlushService.flushCancelled(any())).thenReturn(true);

        collect(handle(Flux.just(JSONUtil.toJsonStr(new FinalTextMessage("最终", null))), new AtomicBoolean()));

        verify(turnFlushService).flushCancelled(any());
        verify(store, never()).getMessages(any());
        verify(store, never()).updateMessages(any(), any());
    }

    @Test
    void doOnComplete_已取消但落库返回false_不写记忆() {
        registry.requestCancel(10L);
        when(turnFlushService.flushCancelled(any())).thenReturn(false);

        collect(handle(Flux.just(aiChunk("x")), new AtomicBoolean()));

        verify(store, never()).getMessages(any());
        verify(store, never()).updateMessages(any(), any());
    }

    @Test
    void doOnComplete_已取消且落库异常_不写记忆且流正常完成() {
        registry.requestCancel(10L);
        doThrow(new RuntimeException("db fail")).when(turnFlushService).flushCancelled(any());

        List<String> out = collect(handle(Flux.just(aiChunk("x")), new AtomicBoolean()));

        assertThat(out).containsExactly("x");
        verify(store, never()).getMessages(any());
    }

    @Test
    void doOnComplete_已取消且写记忆异常_流正常完成() {
        registry.requestCancel(10L);
        when(turnFlushService.flushCancelled(any())).thenReturn(true);
        when(store.getMessages(10L)).thenThrow(new RuntimeException("redis fail"));

        List<String> out = collect(handle(Flux.just(aiChunk("x")), new AtomicBoolean()));

        assertThat(out).containsExactly("x");
        verify(store, never()).updateMessages(any(), any());
    }

    @Test
    void doOnCancel_取消订阅_请求取消并走停止落库() {
        when(turnFlushService.flushCancelled(any())).thenReturn(true);
        when(store.getMessages(10L)).thenReturn(new ArrayList<>(List.of(AiMessage.from("历史"))));
        List<String> out = new ArrayList<>();

        Disposable disposable = handle(Flux.just(aiChunk("模型")).concatWith(Flux.never()), new AtomicBoolean())
                .subscribe(out::add);
        disposable.dispose();

        assertThat(out).containsExactly("模型");
        assertThat(registry.isCancelled("turn-1")).isTrue();
        verify(turnFlushService).flushCancelled(any());
        verify(turnFlushService, never()).flushSuccess(any());
        verify(store).updateMessages(eq(10L), anyList());
    }

    private TurnAccumulator captureFlushed() {
        ArgumentCaptor<TurnAccumulator> captor = ArgumentCaptor.forClass(TurnAccumulator.class);
        verify(turnFlushService).flushSuccess(captor.capture());
        return captor.getValue();
    }
}
