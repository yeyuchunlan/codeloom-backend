package com.yeyuchunlan.codeloombackend.integration.deepseek;

import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpUtil;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class DeepSeekFetchManagerTest {

    private DeepSeekFetchManager manager;

    @BeforeEach
    void setUp() {
        manager = new DeepSeekFetchManager();
        DeepSeekSearchConfig config = new DeepSeekSearchConfig();
        config.setApiKey("sk-test");
        ReflectionTestUtils.setField(manager, "deepSeekSearchConfig", config);
    }

    private static Map<String, Object> stubHttp(MockedStatic<HttpUtil> http, int status, String body) {
        Map<String, Object> captured = new HashMap<>();
        HttpRequest request = mock(HttpRequest.class);
        when(request.header(anyString(), anyString())).thenAnswer(invocation -> {
            captured.put("header:" + invocation.getArgument(0), invocation.getArgument(1));
            return request;
        });
        when(request.contentType(anyString())).thenReturn(request);
        when(request.body(anyString())).thenAnswer(invocation -> {
            captured.put("body", invocation.getArgument(0));
            return request;
        });
        when(request.timeout(anyInt())).thenReturn(request);
        HttpResponse response = mock(HttpResponse.class);
        when(response.getStatus()).thenReturn(status);
        when(response.body()).thenReturn(body);
        when(request.execute()).thenReturn(response);
        http.when(() -> HttpUtil.createPost(anyString())).thenReturn(request);
        return captured;
    }

    @Test
    void fetch_成功_解析标题与正文() {
        try (MockedStatic<HttpUtil> http = mockStatic(HttpUtil.class)) {
            Map<String, Object> captured = stubHttp(http, 200, "{\"title\":\"标题\",\"content\":\"正文\"}");

            DeepSeekFetchManager.FetchResult result = manager.fetch("https://a.com");

            assertThat(result.title()).isEqualTo("标题");
            assertThat(result.content()).isEqualTo("正文");
            assertThat(captured.get("header:Authorization")).isEqualTo("Bearer sk-test");
            assertThat(JSONUtil.parseObj((String) captured.get("body")).getStr("url")).isEqualTo("https://a.com");
        }
    }

    @Test
    void fetch_字段缺失_返回空字符串() {
        try (MockedStatic<HttpUtil> http = mockStatic(HttpUtil.class)) {
            stubHttp(http, 200, "{}");

            DeepSeekFetchManager.FetchResult result = manager.fetch("https://a.com");

            assertThat(result.title()).isEmpty();
            assertThat(result.content()).isEmpty();
        }
    }

    @Test
    void fetch_状态码非200_按语义映射错误消息() {
        Map<Integer, String> expected = new HashMap<>();
        expected.put(402, "平台余额不足");
        expected.put(403, "抓取被安全策略拒绝（403）");
        expected.put(404, "未能提取到网页正文");
        expected.put(408, "抓取服务暂时不可用（HTTP 408）");
        expected.put(429, "抓取服务暂时不可用（HTTP 429）");
        expected.put(500, "抓取服务暂时不可用（HTTP 500）");
        expected.put(502, "抓取服务暂时不可用（HTTP 502）");
        expected.put(503, "抓取服务暂时不可用（HTTP 503）");
        expected.put(504, "抓取服务暂时不可用（HTTP 504）");
        expected.put(400, "抓取失败（HTTP 400）");
        expected.put(418, "抓取失败（HTTP 418）");

        for (Map.Entry<Integer, String> entry : expected.entrySet()) {
            try (MockedStatic<HttpUtil> http = mockStatic(HttpUtil.class)) {
                stubHttp(http, entry.getKey(), "{\"error\":\"x\"}");

                assertThatThrownBy(() -> manager.fetch("https://a.com"))
                        .as("status=%s", entry.getKey())
                        .isInstanceOf(BusinessException.class)
                        .hasMessageContaining(entry.getValue())
                        .extracting("code").isEqualTo(ErrorCode.OPERATION_ERROR.getCode());
            }
        }
    }
}
