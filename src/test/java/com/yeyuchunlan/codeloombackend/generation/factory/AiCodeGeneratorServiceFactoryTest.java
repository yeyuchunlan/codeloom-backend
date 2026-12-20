package com.yeyuchunlan.codeloombackend.generation.factory;

import com.yeyuchunlan.codeloombackend.generation.config.MemoryProperties;
import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.model.TokenCountEstimator;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AiCodeGeneratorServiceFactoryTest {

    private AiCodeGeneratorServiceFactory factory;
    private MemoryProperties properties;
    private ChatMemoryStore memoryStore;
    private TokenCountEstimator estimator;

    @BeforeEach
    void setUp() {
        factory = new AiCodeGeneratorServiceFactory();
        properties = new MemoryProperties();
        Map<Object, List<ChatMessage>> data = new HashMap<>();
        memoryStore = new ChatMemoryStore() {
            @Override
            public List<ChatMessage> getMessages(Object memoryId) {
                return new ArrayList<>(data.getOrDefault(memoryId, List.of()));
            }

            @Override
            public void updateMessages(Object memoryId, List<ChatMessage> messages) {
                data.put(memoryId, new ArrayList<>(messages));
            }

            @Override
            public void deleteMessages(Object memoryId) {
                data.remove(memoryId);
            }
        };
        estimator = mock(TokenCountEstimator.class);
        when(estimator.estimateTokenCountInMessage(any())).thenReturn(1);
        when(estimator.estimateTokenCountInMessages(any())).thenAnswer(invocation -> {
            Iterable<ChatMessage> messages = invocation.getArgument(0);
            int count = 0;
            for (ChatMessage ignored : messages) {
                count++;
            }
            return count;
        });
        ReflectionTestUtils.setField(factory, "redisChatMemoryStore", memoryStore);
        ReflectionTestUtils.setField(factory, "memoryProperties", properties);
        ReflectionTestUtils.setField(factory, "tokenCountEstimator", estimator);
    }

    private ChatMemory buildMemory(long appId, CodeGenTypeEnum type) {
        return ReflectionTestUtils.invokeMethod(factory, "buildChatMemory", appId, type);
    }

    private static List<ChatMessage> userMessages(int count) {
        List<ChatMessage> messages = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            messages.add(UserMessage.from("msg" + i));
        }
        return messages;
    }

    @Test
    void message模式_Vue项目按Vue条数窗口滑窗() {
        properties.setWindowMode("message");
        properties.setMaxMessagesVue(2);
        properties.setMaxMessagesDefault(10);
        ChatMemory memory = buildMemory(99L, CodeGenTypeEnum.VUE_PROJECT);

        memory.add(userMessages(5));

        assertThat(memory.id()).isEqualTo(99L);
        assertThat(memory.messages()).hasSize(2);
        assertThat(((UserMessage) memory.messages().get(0)).singleText()).isEqualTo("msg3");
        assertThat(((UserMessage) memory.messages().get(1)).singleText()).isEqualTo("msg4");
    }

    @Test
    void message模式_HTML与多文件按默认条数窗口滑窗() {
        properties.setWindowMode("message");
        properties.setMaxMessagesVue(10);
        properties.setMaxMessagesDefault(3);

        ChatMemory htmlMemory = buildMemory(1L, CodeGenTypeEnum.HTML);
        htmlMemory.add(userMessages(5));
        ChatMemory multiMemory = buildMemory(2L, CodeGenTypeEnum.MULTI_FILE);
        multiMemory.add(userMessages(5));

        assertThat(htmlMemory.messages()).hasSize(3);
        assertThat(multiMemory.messages()).hasSize(3);
    }

    @Test
    void message模式_忽略大小写() {
        properties.setWindowMode("MESSAGE");
        properties.setMaxMessagesDefault(2);
        properties.setMaxMessagesVue(2);

        ChatMemory memory = buildMemory(1L, CodeGenTypeEnum.HTML);
        memory.add(userMessages(4));

        assertThat(memory.messages()).hasSize(2);
    }

    @Test
    void token模式_按token预算保留最近消息() {
        properties.setWindowMode("token");
        properties.setMaxTokens(3);
        ChatMemory memory = buildMemory(7L, CodeGenTypeEnum.HTML);

        memory.add(userMessages(5));

        assertThat(memory.id()).isEqualTo(7L);
        assertThat(memory.messages().size()).isLessThanOrEqualTo(3);
        assertThat(memory.messages()).isNotEmpty();
        UserMessage last = (UserMessage) memory.messages().get(memory.messages().size() - 1);
        assertThat(last.singleText()).isEqualTo("msg4");
    }
}
