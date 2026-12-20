package com.yeyuchunlan.codeloombackend.generation.memory;

import com.yeyuchunlan.codeloombackend.generation.config.MemoryProperties;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ToolResultMicroCompactorTest {

    private ToolResultMicroCompactor compactor;
    private MemoryProperties properties;
    private ChatMemoryStore store;

    @BeforeEach
    void setUp() {
        compactor = new ToolResultMicroCompactor();
        properties = new MemoryProperties();
        properties.setKeepRecentToolResults(1);
        properties.setMicroCompactMinChars(10);
        store = mock(ChatMemoryStore.class);
        ReflectionTestUtils.setField(compactor, "memoryProperties", properties);
    }

    private static AiMessage aiCall(String id, String name, String args) {
        return AiMessage.from(ToolExecutionRequest.builder().id(id).name(name).arguments(args).build());
    }

    private static ToolExecutionResultMessage toolResult(String id, String name, String text) {
        return ToolExecutionResultMessage.from(id, name, text);
    }

    @Test
    void compactAndPersist_开关关闭_不访问存储() {
        properties.setMicroCompactEnabled(false);

        boolean changed = compactor.compactAndPersist(1L, store);

        assertThat(changed).isFalse();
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
    void compactAndPersist_工具结果不超过保留数_不写回() {
        List<ChatMessage> messages = List.of(
                aiCall("r1", "readFile", "{\"relativeFilePath\":\"a\"}"),
                toolResult("r1", "readFile", "x".repeat(50)));
        when(store.getMessages(1L)).thenReturn(messages);

        assertThat(compactor.compactAndPersist(1L, store)).isFalse();
        verify(store, never()).updateMessages(any(), any());
    }

    @Test
    void compactAndPersist_旧结果超长且在白名单_替换为占位符并写回() {
        AiMessage ai1 = aiCall("r1", "readFile", "{\"relativeFilePath\":\"src/A.vue\"}");
        ToolExecutionResultMessage oldResult = toolResult("r1", "readFile", "x".repeat(50));
        AiMessage ai2 = aiCall("r2", "readFile", "{\"relativeFilePath\":\"src/B.vue\"}");
        ToolExecutionResultMessage recentResult = toolResult("r2", "readFile", "y".repeat(50));
        List<ChatMessage> messages = List.of(ai1, oldResult, ai2, recentResult);
        when(store.getMessages(1L)).thenReturn(messages);

        boolean changed = compactor.compactAndPersist(1L, store);

        assertThat(changed).isTrue();
        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<ChatMessage>> captor =
                org.mockito.ArgumentCaptor.forClass(List.class);
        verify(store).updateMessages(eq(1L), captor.capture());
        List<ChatMessage> written = captor.getValue();
        assertThat(written).hasSize(4);
        assertThat(written.get(0)).isSameAs(ai1);
        assertThat(written.get(2)).isSameAs(ai2);
        assertThat(written.get(3)).isSameAs(recentResult);
        ToolExecutionResultMessage compacted = (ToolExecutionResultMessage) written.get(1);
        assertThat(compacted.id()).isEqualTo("r1");
        assertThat(compacted.toolName()).isEqualTo("readFile");
        assertThat(compacted.text())
                .contains("已读取文件 src/A.vue")
                .contains("readFile");
    }

    @Test
    void compactAndPersist_旧结果未超过最小字符数_不压缩() {
        List<ChatMessage> messages = List.of(
                aiCall("r1", "readFile", "{}"),
                toolResult("r1", "readFile", "x".repeat(10)),
                aiCall("r2", "readFile", "{}"),
                toolResult("r2", "readFile", "y".repeat(50)));
        when(store.getMessages(1L)).thenReturn(messages);

        assertThat(compactor.compactAndPersist(1L, store)).isFalse();
        verify(store, never()).updateMessages(any(), any());
    }

    @Test
    void compactAndPersist_非白名单工具_不压缩() {
        List<ChatMessage> messages = List.of(
                aiCall("r1", "writeFile", "{}"),
                toolResult("r1", "writeFile", "x".repeat(50)),
                aiCall("r2", "readFile", "{}"),
                toolResult("r2", "readFile", "y".repeat(50)));
        when(store.getMessages(1L)).thenReturn(messages);

        assertThat(compactor.compactAndPersist(1L, store)).isFalse();
    }

    @Test
    void compactAndPersist_保留最近N条原文() {
        properties.setKeepRecentToolResults(2);
        List<ChatMessage> messages = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            messages.add(aiCall("r" + i, "searchFiles", "{}"));
            messages.add(toolResult("r" + i, "searchFiles", "x".repeat(50)));
        }
        when(store.getMessages(1L)).thenReturn(messages);

        boolean changed = compactor.compactAndPersist(1L, store);

        assertThat(changed).isTrue();
        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<ChatMessage>> captor =
                org.mockito.ArgumentCaptor.forClass(List.class);
        verify(store).updateMessages(eq(1L), captor.capture());
        List<ChatMessage> written = captor.getValue();
        assertThat(((ToolExecutionResultMessage) written.get(1)).text()).contains("已搜索文件内容");
        assertThat(((ToolExecutionResultMessage) written.get(3)).text()).contains("已搜索文件内容");
        assertThat(((ToolExecutionResultMessage) written.get(5)).text()).isEqualTo("x".repeat(50));
        assertThat(((ToolExecutionResultMessage) written.get(7)).text()).isEqualTo("x".repeat(50));
    }

    @Test
    void 占位符_readFile带路径() {
        assertPlaceholder("readFile", "{\"relativeFilePath\":\"src/App.vue\"}",
                "[已读取文件 src/App.vue，内容已省略；如需内容请重新调用 readFile]");
    }

    @Test
    void 占位符_readFile无路径() {
        assertPlaceholder("readFile", "{}",
                "[已读取文件，内容已省略；如需内容请重新调用 readFile]");
        assertPlaceholder("readFile", "not-json",
                "[已读取文件，内容已省略；如需内容请重新调用 readFile]");
    }

    @Test
    void 占位符_listFiles带路径() {
        assertPlaceholder("listFiles", "{\"relativeDirPath\":\"src\"}",
                "[已列出目录 src 的文件清单，内容已省略；可重新调用 listFiles]");
    }

    @Test
    void 占位符_旧工具名readDir无路径() {
        assertPlaceholder("readDir", "{}",
                "[已列出目录文件清单，内容已省略；可重新调用 listFiles]");
    }

    @Test
    void 占位符_searchFiles() {
        assertPlaceholder("searchFiles", "{\"pattern\":\"foo\"}",
                "[已搜索文件内容，结果已省略；如需结果请重新调用 searchFiles]");
    }

    @Test
    void 占位符_searchImages与旧工具名searchPhotos() {
        assertPlaceholder("searchImages", "{\"query\":\"cat\"}",
                "[已搜索图片，结果已省略；如需图片请重新调用 searchImages]");
        assertPlaceholder("searchPhotos", "{\"query\":\"cat\"}",
                "[已搜索图片，结果已省略；如需图片请重新调用 searchImages]");
    }

    @Test
    void 占位符_readUrl() {
        assertPlaceholder("readUrl", "{\"url\":\"https://example.com\"}",
                "[已阅读网页，正文已省略；如需内容请重新调用 readUrl]");
    }

    @Test
    void 占位符_未识别工具_使用通用文案() {
        properties.setMicroCompactTools(List.of("customTool"));
        assertPlaceholder("customTool", "{}", "[已执行 customTool，结果已省略]");
    }

    @Test
    void 占位符_路径字段兼容path与空白路径() {
        assertPlaceholder("readFile", "{\"path\":\"docs/a.md\"}",
                "[已读取文件 docs/a.md，内容已省略；如需内容请重新调用 readFile]");
        assertPlaceholder("readFile", "{\"relativeFilePath\":\"  \",\"relativeDirPath\":\"lib\"}",
                "[已读取文件 lib，内容已省略；如需内容请重新调用 readFile]");
    }

    @Test
    void 非工具消息_原样保留() {
        UserMessage user = UserMessage.from("hello");
        AiMessage ai = AiMessage.from("world");
        List<ChatMessage> messages = List.of(
                user, ai,
                aiCall("r1", "readFile", "{}"),
                toolResult("r1", "readFile", "x".repeat(50)),
                aiCall("r2", "readFile", "{}"),
                toolResult("r2", "readFile", "y".repeat(50)));
        when(store.getMessages(1L)).thenReturn(messages);

        compactor.compactAndPersist(1L, store);

        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<ChatMessage>> captor =
                org.mockito.ArgumentCaptor.forClass(List.class);
        verify(store).updateMessages(eq(1L), captor.capture());
        assertThat(captor.getValue().get(0)).isSameAs(user);
        assertThat(captor.getValue().get(1)).isSameAs(ai);
    }

    private void assertPlaceholder(String toolName, String args, String expectedText) {
        List<ChatMessage> messages = List.of(
                aiCall("r1", toolName, args),
                toolResult("r1", toolName, "x".repeat(50)),
                aiCall("r2", toolName, args),
                toolResult("r2", toolName, "y".repeat(50)));
        ChatMemoryStore localStore = mock(ChatMemoryStore.class);
        when(localStore.getMessages(1L)).thenReturn(messages);

        boolean changed = compactor.compactAndPersist(1L, localStore);

        assertThat(changed).isTrue();
        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<ChatMessage>> captor =
                org.mockito.ArgumentCaptor.forClass(List.class);
        verify(localStore).updateMessages(eq(1L), captor.capture());
        ToolExecutionResultMessage compacted = (ToolExecutionResultMessage) captor.getValue().get(1);
        assertThat(compacted.text()).isEqualTo(expectedText);
    }
}
