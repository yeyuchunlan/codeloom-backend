package com.yeyuchunlan.codeloombackend.core.memory;

import com.yeyuchunlan.codeloombackend.config.MemoryProperties;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ToolResultMicroCompactorTest {

    private static final String LONG_TEXT = "content-".repeat(60);

    private ToolResultMicroCompactor compactor;
    private InMemoryStore store;

    @BeforeEach
    void setUp() {
        MemoryProperties properties = new MemoryProperties();
        compactor = new ToolResultMicroCompactor();
        ReflectionTestUtils.setField(compactor, "memoryProperties", properties);
        store = new InMemoryStore();
    }

    @Test
    void compactsOldWhitelistedResultsAndPreservesPairing() {
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(SystemMessage.from("system"));
        messages.add(UserMessage.from("读取文件"));
        messages.add(aiWithReadFileCalls(10));
        for (int i = 0; i < 10; i++) {
            messages.add(ToolExecutionResultMessage.from("t" + i, "readFile", LONG_TEXT));
        }
        store.put(1L, messages);

        assertTrue(compactor.compactAndPersist(1L, store));

        List<ChatMessage> result = store.messages.get(1L);
        assertEquals(messages.size(), result.size());
        for (int i = 0; i < 10; i++) {
            ToolExecutionResultMessage toolResult = (ToolExecutionResultMessage) result.get(3 + i);
            assertEquals("t" + i, toolResult.id());
            assertEquals("readFile", toolResult.toolName());
            if (i < 2) {
                assertTrue(toolResult.text().contains("内容已省略"));
                assertTrue(toolResult.text().contains("src/f" + i + ".vue"));
            } else {
                assertEquals(LONG_TEXT, toolResult.text());
            }
        }
    }

    @Test
    void keepsExactlyKeepRecentResultsUntouched() {
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(aiWithReadFileCalls(8));
        for (int i = 0; i < 8; i++) {
            messages.add(ToolExecutionResultMessage.from("t" + i, "readFile", LONG_TEXT));
        }
        store.put(1L, messages);

        assertFalse(compactor.compactAndPersist(1L, store));
        assertEquals(LONG_TEXT, ((ToolExecutionResultMessage) store.messages.get(1L).get(1)).text());
    }

    @Test
    void skipsShortResults() {
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(aiWithReadFileCalls(10));
        for (int i = 0; i < 10; i++) {
            messages.add(ToolExecutionResultMessage.from("t" + i, "readFile", "ok"));
        }
        store.put(1L, messages);

        assertFalse(compactor.compactAndPersist(1L, store));
    }

    @Test
    void skipsNonWhitelistedTools() {
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(aiWithReadFileCalls(10));
        for (int i = 0; i < 10; i++) {
            messages.add(ToolExecutionResultMessage.from("t" + i, "searchWeb", LONG_TEXT));
        }
        store.put(1L, messages);

        assertFalse(compactor.compactAndPersist(1L, store));
    }

    @Test
    void isIdempotent() {
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(aiWithReadFileCalls(10));
        for (int i = 0; i < 10; i++) {
            messages.add(ToolExecutionResultMessage.from("t" + i, "readFile", LONG_TEXT));
        }
        store.put(1L, messages);

        assertTrue(compactor.compactAndPersist(1L, store));
        assertFalse(compactor.compactAndPersist(1L, store));
    }

    @Test
    void fallsBackToGenericPlaceholderWhenArgumentsInvalid() {
        List<ChatMessage> messages = new ArrayList<>();
        List<ToolExecutionRequest> requests = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            requests.add(ToolExecutionRequest.builder()
                    .id("t" + i).name("readFile").arguments("{not json").build());
        }
        messages.add(AiMessage.builder().text("").toolExecutionRequests(requests).build());
        for (int i = 0; i < 10; i++) {
            messages.add(ToolExecutionResultMessage.from("t" + i, "readFile", LONG_TEXT));
        }
        store.put(1L, messages);

        assertTrue(compactor.compactAndPersist(1L, store));
        assertEquals("[已读取文件，内容已省略；如需内容请重新调用 readFile]",
                ((ToolExecutionResultMessage) store.messages.get(1L).get(1)).text());
    }

    @Test
    void compressesSearchPhotosWithResearchHint() {
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(aiWithReadFileCalls(10));
        for (int i = 0; i < 10; i++) {
            messages.add(ToolExecutionResultMessage.from("t" + i, "searchPhotos", LONG_TEXT));
        }
        store.put(1L, messages);

        assertTrue(compactor.compactAndPersist(1L, store));
        assertEquals("[已搜索图片，结果已省略；如需图片请重新调用 searchPhotos]",
                ((ToolExecutionResultMessage) store.messages.get(1L).get(1)).text());
    }

    private AiMessage aiWithReadFileCalls(int count) {
        List<ToolExecutionRequest> requests = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            requests.add(ToolExecutionRequest.builder()
                    .id("t" + i).name("readFile")
                    .arguments("{\"relativeFilePath\":\"src/f" + i + ".vue\"}")
                    .build());
        }
        return AiMessage.builder().text("").toolExecutionRequests(requests).build();
    }

    private static class InMemoryStore implements ChatMemoryStore {

        private final Map<Object, List<ChatMessage>> messages = new HashMap<>();

        void put(Object memoryId, List<ChatMessage> value) {
            messages.put(memoryId, new ArrayList<>(value));
        }

        @Override
        public List<ChatMessage> getMessages(Object memoryId) {
            return messages.get(memoryId);
        }

        @Override
        public void updateMessages(Object memoryId, List<ChatMessage> value) {
            messages.put(memoryId, value);
        }

        @Override
        public void deleteMessages(Object memoryId) {
            messages.remove(memoryId);
        }
    }
}
