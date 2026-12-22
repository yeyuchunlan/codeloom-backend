package com.yeyuchunlan.codeloombackend.generation.factory;

import com.yeyuchunlan.codeloombackend.generation.config.MemoryProperties;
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

    private ChatMemory buildMemory(long appId) {
        return ReflectionTestUtils.invokeMethod(factory, "buildChatMemory", appId);
    }

    private static List<ChatMessage> userMessages(int count) {
        List<ChatMessage> messages = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            messages.add(UserMessage.from("msg" + i));
        }
        return messages;
    }

    @Test
    void 按token预算保留最近消息() {
        properties.setMaxTokens(3);
        ChatMemory memory = buildMemory(7L);

        memory.add(userMessages(5));

        assertThat(memory.id()).isEqualTo(7L);
        assertThat(memory.messages().size()).isLessThanOrEqualTo(3);
        assertThat(memory.messages()).isNotEmpty();
        UserMessage last = (UserMessage) memory.messages().get(memory.messages().size() - 1);
        assertThat(last.singleText()).isEqualTo("msg4");
    }
}
