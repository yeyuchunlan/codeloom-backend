package com.yeyuchunlan.codeloombackend.integration.deepseek;

import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpUtil;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.model.search.WebSearchResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class DeepSeekSearchManagerTest {

    private DeepSeekSearchManager manager;

    @BeforeEach
    void setUp() {
        manager = new DeepSeekSearchManager();
        DeepSeekSearchConfig config = new DeepSeekSearchConfig();
        config.setApiKey("sk-test");
        ReflectionTestUtils.setField(manager, "deepSeekSearchConfig", config);
    }

    private static Map<String, Object> stubHttp(MockedStatic<HttpUtil> http, String responseBody) {
        Map<String, Object> captured = new HashMap<>();
        HttpRequest request = mock(HttpRequest.class);
        when(request.header(anyString(), anyString())).thenAnswer(invocation -> {
            captured.put("header:" + invocation.getArgument(0), invocation.getArgument(1));
            return request;
        });
        when(request.contentType(anyString())).thenAnswer(invocation -> {
            captured.put("contentType", invocation.getArgument(0));
            return request;
        });
        when(request.body(anyString())).thenAnswer(invocation -> {
            captured.put("body", invocation.getArgument(0));
            return request;
        });
        when(request.timeout(anyInt())).thenAnswer(invocation -> {
            captured.put("timeout", invocation.getArgument(0));
            return request;
        });
        HttpResponse response = mock(HttpResponse.class);
        when(response.body()).thenReturn(responseBody);
        when(request.execute()).thenReturn(response);
        http.when(() -> HttpUtil.createPost(anyString())).thenAnswer(invocation -> {
            captured.put("url", invocation.getArgument(0));
            return request;
        });
        return captured;
    }

    @Test
    void search_发送请求并解析结果() {
        String body = "{\"results\":["
                + "{\"title\":\"t1\",\"url\":\"u1\",\"summary\":\"s1\",\"date\":\"2026-01-01\"},"
                + "{\"title\":\"t2\",\"url\":\"u2\",\"summary\":\"s2\"}]}";
        try (MockedStatic<HttpUtil> http = mockStatic(HttpUtil.class)) {
            Map<String, Object> captured = stubHttp(http, body);

            List<WebSearchResult> results = manager.search("鸣潮 弗洛洛", 5);

            assertThat(results).hasSize(2);
            assertThat(results.get(0).getTitle()).isEqualTo("t1");
            assertThat(results.get(0).getUrl()).isEqualTo("u1");
            assertThat(results.get(0).getSummary()).isEqualTo("s1");
            assertThat(results.get(0).getDate()).isEqualTo("2026-01-01");
            assertThat(results.get(1).getTitle()).isEqualTo("t2");

            assertThat(captured.get("url")).isEqualTo("https://api.deepseek.com/v1/tools/search");
            assertThat(captured.get("header:Authorization")).isEqualTo("Bearer sk-test");
            assertThat(captured.get("contentType")).isEqualTo("application/json");
            assertThat(captured.get("timeout")).isEqualTo(15000);
            var requestJson = JSONUtil.parseObj((String) captured.get("body"));
            assertThat(requestJson.getStr("query")).isEqualTo("鸣潮 弗洛洛");
            assertThat(requestJson.getInt("count")).isEqualTo(5);
            assertThat(requestJson.getBool("need_content")).isFalse();
        }
    }

    @Test
    void search_结果为空或缺失_返回空列表() {
        try (MockedStatic<HttpUtil> http = mockStatic(HttpUtil.class)) {
            stubHttp(http, "{}");
            assertThat(manager.search("q", 5)).isEmpty();
        }
        try (MockedStatic<HttpUtil> http = mockStatic(HttpUtil.class)) {
            stubHttp(http, "{\"results\":[]}");
            assertThat(manager.search("q", 5)).isEmpty();
        }
    }

    @Test
    void search_请求异常_向上抛出() {
        try (MockedStatic<HttpUtil> http = mockStatic(HttpUtil.class)) {
            http.when(() -> HttpUtil.createPost(anyString())).thenThrow(new RuntimeException("network"));

            assertThatThrownBy(() -> manager.search("q", 5))
                    .isInstanceOf(RuntimeException.class)
                    .hasMessage("network");
        }
    }
}
