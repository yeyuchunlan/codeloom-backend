package com.yeyuchunlan.codeloombackend.generation.memory;

import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.generation.config.MemoryProperties;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.TokenCountEstimator;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ToolResultMicroCompactorTest {

    private ToolResultMicroCompactor compactor;
    private MemoryProperties properties;
    private TokenCountEstimator estimator;
    private ChatMemoryStore store;

    @BeforeEach
    void setUp() {
        compactor = new ToolResultMicroCompactor();
        properties = new MemoryProperties();
        properties.setMaxTokens(100);
        properties.setCompactTriggerRatio(0.5);
        properties.setKeepRecentTurns(1);
        properties.setMicroCompactMinChars(20);
        estimator = mock(TokenCountEstimator.class);
        when(estimator.estimateTokenCountInMessages(any())).thenReturn(100);
        store = mock(ChatMemoryStore.class);
        ReflectionTestUtils.setField(compactor, "memoryProperties", properties);
        ReflectionTestUtils.setField(compactor, "tokenCountEstimator", estimator);
    }

    private static AiMessage aiCall(String id, String name, String args) {
        return AiMessage.from(ToolExecutionRequest.builder().id(id).name(name).arguments(args).build());
    }

    private static ToolExecutionResultMessage toolResult(String id, String name, String text) {
        return ToolExecutionResultMessage.from(id, name, text);
    }

    private static List<ChatMessage> turn(String userId, List<ChatMessage> body) {
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(UserMessage.from(userId));
        messages.addAll(body);
        messages.add(AiMessage.from("完成 " + userId));
        return messages;
    }

    private static List<ChatMessage> toolTurn(String id, String tool, String args, String result) {
        return turn(id, List.of(aiCall("call-" + id, tool, args), toolResult("call-" + id, tool, result)));
    }

    private static List<ChatMessage> conversation(List<List<ChatMessage>> turns) {
        List<ChatMessage> messages = new ArrayList<>();
        turns.forEach(messages::addAll);
        return messages;
    }

    private static List<ChatMessage> twoTurns(String tool, String args, String result) {
        return conversation(List.of(
                toolTurn("old", tool, args, result),
                turn("recent", List.of())));
    }

    private static List<ChatMessage> withRecentTurns(List<ChatMessage> oldTurn, int recentCount) {
        List<List<ChatMessage>> turns = new ArrayList<>();
        turns.add(oldTurn);
        for (int i = 0; i < recentCount; i++) {
            turns.add(turn("recent-" + i, List.of()));
        }
        return conversation(turns);
    }

    private String compactedResult(List<ChatMessage> messages, String id) {
        List<ChatMessage> compacted = compactor.compactIfNeeded(messages);
        return compacted.stream()
                .filter(ToolExecutionResultMessage.class::isInstance)
                .map(ToolExecutionResultMessage.class::cast)
                .filter(message -> message.id().equals(id))
                .findFirst()
                .orElseThrow()
                .text();
    }

    @Test
    void compactAndPersist_开关关闭_不访问存储() {
        properties.setMicroCompactEnabled(false);

        assertThat(compactor.compactAndPersist(1L, store)).isFalse();
        verifyNoInteractions(store);
    }

    @Test
    void compactAndPersist_存储为空_返回false() {
        when(store.getMessages(1L)).thenReturn(null);
        assertThat(compactor.compactAndPersist(1L, store)).isFalse();

        when(store.getMessages(1L)).thenReturn(List.of());
        assertThat(compactor.compactAndPersist(1L, store)).isFalse();
        verify(store, never()).updateMessages(any(), any());
    }

    @Test
    void 未达到水位_不改写历史消息() {
        when(estimator.estimateTokenCountInMessages(any())).thenReturn(50);
        List<ChatMessage> messages = twoTurns(
                "readFile", "{\"relativeFilePath\":\"src/App.vue\"}", "x".repeat(1000));
        when(store.getMessages(1L)).thenReturn(messages);

        assertThat(compactor.compactIfNeeded(messages)).isSameAs(messages);
        assertThat(compactor.compactAndPersist(1L, store)).isFalse();
        verify(store, never()).updateMessages(any(), any());
    }

    @Test
    void 达到水位_只压较早完整轮次_最近轮次原文不变() {
        properties.setKeepRecentTurns(2);
        List<ChatMessage> oldResult = List.of(
                aiCall("call-old", "readFile", "{\"relativeFilePath\":\"src/App.vue\"}"),
                toolResult("call-old", "readFile",
                        "[文件 src/App.vue，共 400 行，本次 1-200 行]\n" + "代码\n".repeat(1000)));
        List<ChatMessage> messages = withRecentTurns(turn("old", oldResult), 2);
        List<ChatMessage> recentMessages = new ArrayList<>(messages);
        recentMessages.addAll(turn("latest", List.of()));
        messages = recentMessages;

        List<ChatMessage> compacted = compactor.compactIfNeeded(messages);

        assertThat(compacted).isNotSameAs(messages);
        ToolExecutionResultMessage old = (ToolExecutionResultMessage) compacted.get(2);
        assertThat(old.text())
                .contains("src/App.vue")
                .contains("共 400 行")
                .contains("数据库保留完整内容")
                .doesNotContain("重新调用");
        assertThat(compacted.subList(compacted.size() - 6, compacted.size()))
                .isEqualTo(messages.subList(messages.size() - 6, messages.size()));
    }

    @Test
    void writeFile旧轮次_压缩文件内容参数但保留调用配对() {
        String content = "const x = 1;\n".repeat(1000);
        String args = JSONUtil.createObj()
                .set("relativeFilePath", "src/App.vue")
                .set("content", content)
                .toString();
        List<ChatMessage> messages = twoTurns("writeFile", args, "文件写入成功: src/App.vue");

        List<ChatMessage> compacted = compactor.compactIfNeeded(messages);

        AiMessage oldCall = (AiMessage) compacted.get(1);
        ToolExecutionRequest request = oldCall.toolExecutionRequests().get(0);
        assertThat(request.id()).isEqualTo("call-old");
        assertThat(request.name()).isEqualTo("writeFile");
        assertThat(request.arguments())
                .contains("src/App.vue")
                .contains("历史写入内容已省略")
                .doesNotContain(content);
        assertThat(((ToolExecutionResultMessage) compacted.get(2)).id()).isEqualTo("call-old");
        assertThat(((ToolExecutionResultMessage) compacted.get(2)).text()).contains("写入成功");
    }

    @Test
    void editFile旧轮次_压缩新旧片段参数() {
        String oldString = "旧代码\n".repeat(500);
        String newString = "新代码\n".repeat(500);
        String args = JSONUtil.createObj()
                .set("relativeFilePath", "src/App.vue")
                .set("oldString", oldString)
                .set("newString", newString)
                .toString();

        List<ChatMessage> compacted = compactor.compactIfNeeded(
                twoTurns("editFile", args, "文件修改成功"));

        String compactedArgs = ((AiMessage) compacted.get(1)).toolExecutionRequests().get(0).arguments();
        assertThat(compactedArgs)
                .contains("src/App.vue")
                .contains("历史旧片段已省略")
                .contains("历史新片段已省略")
                .doesNotContain(oldString)
                .doesNotContain(newString);
    }

    @Test
    void readFile摘要_保留路径与读取范围() {
        String original = "[文件 src/App.vue，共 400 行，本次 1-200 行]\n" + "a".repeat(5000);

        String summary = compactedResult(
                twoTurns("readFile", "{\"relativeFilePath\":\"src/App.vue\"}", original), "call-old");

        assertThat(summary)
                .contains("src/App.vue")
                .contains("共 400 行")
                .contains("本次 1-200 行")
                .doesNotContain("重新调用");
    }

    @Test
    void listFiles摘要_保留目录数量与少量路径() {
        StringBuilder original = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            original.append("src/components/feature-").append(i).append("/VeryLongComponentName").append(i)
                    .append(".vue\n");
        }

        String summary = compactedResult(
                twoTurns("listFiles", "{\"relativeDirPath\":\"src\"}", original.toString()), "call-old");

        assertThat(summary)
                .contains("src")
                .contains("共 40 个路径")
                .contains("feature-0")
                .doesNotContain("feature-39");
    }

    @Test
    void searchFiles摘要_保留查询与少量命中() {
        String original = "src/a.vue:1: const foo = 1\n".repeat(100);

        String summary = compactedResult(
                twoTurns("searchFiles", "{\"pattern\":\"foo\"}", original), "call-old");

        assertThat(summary)
                .contains("pattern=foo")
                .contains("结果 100 行")
                .contains("src/a.vue:1")
                .doesNotContain("重新调用");
    }

    @Test
    void searchImages摘要_保留查询与图片地址() {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < 20; i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append("{\"title\":\"图片").append(i)
                    .append("\",\"url\":\"https://example.com/image-").append(i).append(".jpg\"}");
        }
        json.append(']');

        String summary = compactedResult(
                twoTurns("searchImages", "{\"query\":\"咖啡店\"}", json.toString()), "call-old");

        assertThat(summary)
                .contains("query=咖啡店")
                .contains("共 20 条")
                .contains("https://example.com/image-0.jpg")
                .doesNotContain("image-10.jpg");
    }

    @Test
    void readUrl摘要_保留地址与标题() {
        String original = "标题：示例文章\n\n" + "正文".repeat(3000);

        String summary = compactedResult(
                twoTurns("readUrl", "{\"url\":\"https://example.com/a\"}", original), "call-old");

        assertThat(summary)
                .contains("https://example.com/a")
                .contains("示例文章")
                .contains("正文已省略");
    }

    @Test
    void 错误结果_保持原文() {
        String error = "错误：文件不存在或不是文件 - src/missing.vue";

        assertThat(compactedResult(
                twoTurns("readFile", "{\"relativeFilePath\":\"src/missing.vue\"}", error), "call-old"))
                .isEqualTo(error);
    }

    @Test
    void 非结果白名单_结果保持原文() {
        String result = "网页搜索摘要".repeat(500);

        assertThat(compactedResult(
                twoTurns("searchWeb", "{\"query\":\"test\"}", result), "call-old"))
                .isEqualTo(result);
    }

    @Test
    void 连续压缩_已压缩结果保持不变() {
        List<ChatMessage> messages = twoTurns("readFile", "{\"relativeFilePath\":\"src/App.vue\"}",
                "[文件 src/App.vue，共 400 行，本次 1-200 行]\n" + "代码\n".repeat(1000));

        List<ChatMessage> once = compactor.compactIfNeeded(messages);
        List<ChatMessage> twice = compactor.compactIfNeeded(once);

        assertThat(twice).isSameAs(once);
        assertThat(((ToolExecutionResultMessage) twice.get(2)).text())
                .isEqualTo(((ToolExecutionResultMessage) once.get(2)).text());
    }

    @Test
    void 连续压缩_已替换的参数占位符保持不变() {
        String content = "const x = 1;\n".repeat(1000);
        String writeArgs = JSONUtil.createObj()
                .set("relativeFilePath", "src/App.vue")
                .set("content", content)
                .toString();
        String editArgs = JSONUtil.createObj()
                .set("relativeFilePath", "src/App.vue")
                .set("oldString", "旧代码\n".repeat(500))
                .set("newString", "新代码\n".repeat(500))
                .toString();
        for (String args : List.of(writeArgs, editArgs)) {
            String tool = args.equals(writeArgs) ? "writeFile" : "editFile";
            List<ChatMessage> once = compactor.compactIfNeeded(
                    twoTurns(tool, args, "文件操作成功"));
            List<ChatMessage> twice = compactor.compactIfNeeded(once);

            assertThat(twice).isSameAs(once);
            assertThat(((AiMessage) twice.get(1)).toolExecutionRequests().get(0).arguments())
                    .isEqualTo(((AiMessage) once.get(1)).toolExecutionRequests().get(0).arguments());
        }
    }
}
