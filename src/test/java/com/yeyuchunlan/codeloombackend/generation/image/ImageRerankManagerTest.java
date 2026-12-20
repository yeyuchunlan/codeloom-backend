package com.yeyuchunlan.codeloombackend.generation.image;

import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import com.yeyuchunlan.codeloombackend.model.image.ImageCandidate;
import com.yeyuchunlan.codeloombackend.utils.SpringContextUtil;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.Content;
import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.data.message.AiMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ImageRerankManagerTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0, 0, 0};
    private static final byte[] WEBP = {'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P', 0};

    private ImageRerankManager manager;
    private ChatModel chatModel;

    @BeforeEach
    void setUp() {
        manager = new ImageRerankManager();
        chatModel = mock(ChatModel.class);
        ApplicationContext context = mock(ApplicationContext.class);
        when(context.getBean("visionChatModelPrototype", ChatModel.class)).thenReturn(chatModel);
        SpringContextUtil util = new SpringContextUtil();
        util.setApplicationContext(context);
    }

    @AfterEach
    void tearDown() {
        ReflectionTestUtils.setField(SpringContextUtil.class, "applicationContext", null);
    }

    private static ImageCandidate candidate(String thumbUrl) {
        return new ImageCandidate("title", thumbUrl, thumbUrl, 800, 600, "pixabay");
    }

    private static void stubHttp(MockedStatic<HttpRequest> http, Map<String, byte[]> responses) {
        http.when(() -> HttpRequest.get(anyString())).thenAnswer(invocation -> {
            String url = invocation.getArgument(0);
            if ("http://throw".equals(url)) {
                throw new RuntimeException("network error");
            }
            HttpRequest request = mock(HttpRequest.class);
            when(request.timeout(anyInt())).thenReturn(request);
            HttpResponse response = mock(HttpResponse.class);
            byte[] body = responses.get(url);
            if (body == null) {
                when(response.isOk()).thenReturn(false);
            } else {
                when(response.isOk()).thenReturn(true);
                when(response.bodyBytes()).thenReturn(body);
            }
            when(request.execute()).thenReturn(response);
            return request;
        });
    }

    private void stubChat(String text) {
        when(chatModel.chat(any(ChatRequest.class))).thenReturn(
                ChatResponse.builder().aiMessage(AiMessage.from(text)).build());
    }

    @Test
    void 候选为空_返回null() {
        assertThat(manager.rerank("q", "photo", 3, List.of())).isNull();
        verifyNoInteractions(chatModel);
    }

    @Test
    void 缩略图全部下载失败_返回null() {
        try (MockedStatic<HttpRequest> http = mockStatic(HttpRequest.class)) {
            stubHttp(http, Map.of());
            List<ImageCandidate> candidates = List.of(candidate("http://a"), candidate("http://b"));

            ImageRerankManager.RerankResult result = manager.rerank("q", "photo", 3, candidates);

            assertThat(result).isNull();
            verifyNoInteractions(chatModel);
        }
    }

    @Test
    void 缩略图下载抛异常_视为失败并跳过() {
        try (MockedStatic<HttpRequest> http = mockStatic(HttpRequest.class)) {
            stubHttp(http, Map.of());
            List<ImageCandidate> candidates = List.of(candidate("http://throw"));

            assertThat(manager.rerank("q", "photo", 3, candidates)).isNull();
            verifyNoInteractions(chatModel);
        }
    }

    @Test
    void 缩略图格式非法_全部跳过_返回null() {
        try (MockedStatic<HttpRequest> http = mockStatic(HttpRequest.class)) {
            stubHttp(http, Map.of("http://bad", "not-an-image".getBytes(StandardCharsets.UTF_8)));
            List<ImageCandidate> candidates = List.of(candidate("http://bad"));

            assertThat(manager.rerank("q", "photo", 3, candidates)).isNull();
            verifyNoInteractions(chatModel);
        }
    }

    @Test
    void 支持JPEG_PNG_WEBP_并映射回原候选编号() {
        try (MockedStatic<HttpRequest> http = mockStatic(HttpRequest.class)) {
            stubHttp(http, Map.of("http://png", PNG, "http://jpg", JPEG, "http://webp", WEBP));
            stubChat("{\"selected\":[1,2,3],\"descriptions\":{\"1\":\"p\",\"2\":\"j\",\"3\":\"w\"}}");
            List<ImageCandidate> candidates = List.of(
                    candidate("http://fail"), candidate("http://png"),
                    candidate("http://jpg"), candidate("http://webp"));

            ImageRerankManager.RerankResult result = manager.rerank("q", "photo", 3, candidates);

            assertThat(result).isNotNull();
            assertThat(result.selected()).containsExactly(2, 3, 4);
            assertThat(result.descriptions()).containsEntry(2, "p").containsEntry(3, "j").containsEntry(4, "w");

            ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
            verify(chatModel).chat(captor.capture());
            List<ChatMessage> messages = captor.getValue().messages();
            assertThat(messages).hasSize(2);
            assertThat(messages.get(0)).isInstanceOf(SystemMessage.class);
            UserMessage userMessage = (UserMessage) messages.get(1);
            List<Content> contents = userMessage.contents();
            assertThat(contents.get(0)).isInstanceOf(TextContent.class);
            assertThat(((TextContent) contents.get(0)).text())
                    .contains("搜索需求：q")
                    .contains("图片类型：photo")
                    .contains("最多选 3 张");
            assertThat(contents.stream().filter(ImageContent.class::isInstance)).hasSize(3);
            List<String> mimes = contents.stream()
                    .filter(ImageContent.class::isInstance)
                    .map(content -> ((ImageContent) content).image().mimeType())
                    .toList();
            assertThat(mimes).containsExactly("image/png", "image/jpeg", "image/webp");
            List<String> texts = contents.stream()
                    .filter(TextContent.class::isInstance)
                    .map(content -> ((TextContent) content).text())
                    .toList();
            assertThat(texts).contains("图片1：", "图片2：", "图片3：");
        }
    }

    @Test
    void VLM编号越界与重复_被过滤且数量不超过count() {
        try (MockedStatic<HttpRequest> http = mockStatic(HttpRequest.class)) {
            stubHttp(http, Map.of("http://a", JPEG, "http://b", JPEG, "http://c", JPEG));
            stubChat("{\"selected\":[1,1,99,0,2,3],\"descriptions\":{\"1\":\"a\",\"2\":\"  \",\"3\":\"c\"}}");
            List<ImageCandidate> candidates = List.of(
                    candidate("http://a"), candidate("http://b"), candidate("http://c"));

            ImageRerankManager.RerankResult result = manager.rerank("q", "photo", 2, candidates);

            assertThat(result).isNotNull();
            assertThat(result.selected()).containsExactly(1, 2);
            assertThat(result.descriptions()).containsOnlyKeys(1);
            assertThat(result.descriptions().get(1)).isEqualTo("a");
        }
    }

    @Test
    void 部分候选下载失败_编号映射正确() {
        try (MockedStatic<HttpRequest> http = mockStatic(HttpRequest.class)) {
            stubHttp(http, Map.of("http://jpg", JPEG, "http://png", PNG));
            stubChat("{\"selected\":[2],\"descriptions\":{\"2\":\"second\"}}");
            List<ImageCandidate> candidates = List.of(
                    candidate("http://fail"), candidate("http://jpg"), candidate("http://png"));

            ImageRerankManager.RerankResult result = manager.rerank("q", "photo", 3, candidates);

            assertThat(result).isNotNull();
            assertThat(result.selected()).containsExactly(3);
            assertThat(result.descriptions()).containsEntry(3, "second");
        }
    }

    @Test
    void VLM返回空选中列表_返回空结果对象() {
        try (MockedStatic<HttpRequest> http = mockStatic(HttpRequest.class)) {
            stubHttp(http, Map.of("http://a", JPEG));
            stubChat("{\"selected\":[]}");

            ImageRerankManager.RerankResult result = manager.rerank(
                    "q", "photo", 3, List.of(candidate("http://a")));

            assertThat(result).isNotNull();
            assertThat(result.selected()).isEmpty();
            assertThat(result.descriptions()).isEmpty();
        }
    }

    @Test
    void VLM输出非JSON或缺少selected_返回null() {
        try (MockedStatic<HttpRequest> http = mockStatic(HttpRequest.class)) {
            stubHttp(http, Map.of("http://a", JPEG));
            List<ImageCandidate> candidates = List.of(candidate("http://a"));

            stubChat("no json here");
            assertThat(manager.rerank("q", "photo", 3, candidates)).isNull();

            stubChat("{}");
            assertThat(manager.rerank("q", "photo", 3, candidates)).isNull();

            stubChat("   ");
            assertThat(manager.rerank("q", "photo", 3, candidates)).isNull();

            stubChat("{bad}");
            assertThat(manager.rerank("q", "photo", 3, candidates)).isNull();
        }
    }

    @Test
    void VLM调用异常_返回null() {
        try (MockedStatic<HttpRequest> http = mockStatic(HttpRequest.class)) {
            stubHttp(http, Map.of("http://a", JPEG));
            when(chatModel.chat(any(ChatRequest.class))).thenThrow(new RuntimeException("vlm down"));

            ImageRerankManager.RerankResult result = manager.rerank(
                    "q", "photo", 3, List.of(candidate("http://a")));

            assertThat(result).isNull();
        }
    }
}
