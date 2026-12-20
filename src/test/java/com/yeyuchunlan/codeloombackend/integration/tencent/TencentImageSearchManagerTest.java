package com.yeyuchunlan.codeloombackend.integration.tencent;

import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.model.image.ImageCandidate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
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

class TencentImageSearchManagerTest {

    private TencentImageSearchManager manager;
    private TencentImageSearchConfig config;

    @BeforeEach
    void setUp() {
        manager = new TencentImageSearchManager();
        config = new TencentImageSearchConfig();
        config.setSecretId("AKIDTEST");
        config.setSecretKey("SECRETTEST");
        ReflectionTestUtils.setField(manager, "tencentImageSearchConfig", config);
    }

    private static Map<String, String> stubHttp(MockedStatic<HttpRequest> http, String responseBody) {
        Map<String, String> headers = new HashMap<>();
        HttpRequest request = mock(HttpRequest.class);
        when(request.header(anyString(), anyString())).thenAnswer(invocation -> {
            headers.put(invocation.getArgument(0), invocation.getArgument(1));
            return request;
        });
        when(request.contentType(anyString())).thenAnswer(invocation -> {
            headers.put("Content-Type", invocation.getArgument(0));
            return request;
        });
        when(request.body(anyString())).thenAnswer(invocation -> {
            headers.put("__body__", invocation.getArgument(0));
            return request;
        });
        when(request.timeout(anyInt())).thenReturn(request);
        HttpResponse response = mock(HttpResponse.class);
        when(response.body()).thenReturn(responseBody);
        when(request.execute()).thenReturn(response);
        http.when(() -> HttpRequest.post(anyString())).thenReturn(request);
        return headers;
    }

    @Test
    void searchByText_解析Images字符串数组为候选() {
        String imageJson = "{\"title\":\"t\",\"origPicUrl\":\"http://o\",\"thumbnailUrl\":\"http://th\","
                + "\"origPicWidth\":800,\"origPicHeight\":600}";
        String body = "{\"Response\":{\"Images\":[" + cn.hutool.json.JSONUtil.toJsonStr(imageJson) + "]}}";

        try (MockedStatic<HttpRequest> http = mockStatic(HttpRequest.class)) {
            Map<String, String> headers = stubHttp(http, body);

            List<ImageCandidate> candidates = manager.searchByText("咖啡");

            assertThat(candidates).hasSize(1);
            ImageCandidate c = candidates.get(0);
            assertThat(c.getTitle()).isEqualTo("t");
            assertThat(c.getOrigUrl()).isEqualTo("http://o");
            assertThat(c.getThumbnailUrl()).isEqualTo("http://th");
            assertThat(c.getWidth()).isEqualTo(800);
            assertThat(c.getHeight()).isEqualTo(600);
            assertThat(c.getSource()).isEqualTo("tencent");

            assertThat(headers.get("Host")).isEqualTo("wimgs.tencentcloudapi.com");
            assertThat(headers.get("X-TC-Action")).isEqualTo("SearchByText");
            assertThat(headers.get("X-TC-Version")).isEqualTo("2025-11-06");
            assertThat(headers.get("Content-Type")).isEqualTo("application/json; charset=utf-8");
            assertThat(headers.get("__body__")).isEqualTo("{\"Query\":\"咖啡\"}");
            String timestamp = headers.get("X-TC-Timestamp");
            assertThat(timestamp).isNotBlank();
            String expectedDate = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC)
                    .format(Instant.ofEpochSecond(Long.parseLong(timestamp)));
            assertThat(headers.get("Authorization"))
                    .startsWith("TC3-HMAC-SHA256 Credential=AKIDTEST/" + expectedDate + "/wimgs/tc3_request, "
                            + "SignedHeaders=content-type;host;x-tc-action, Signature=")
                    .hasSizeGreaterThan(100);
        }
    }

    @Test
    void searchByText_Images为空或缺失_返回空列表() {
        try (MockedStatic<HttpRequest> http = mockStatic(HttpRequest.class)) {
            stubHttp(http, "{\"Response\":{}}");
            assertThat(manager.searchByText("q")).isEmpty();
        }
        try (MockedStatic<HttpRequest> http = mockStatic(HttpRequest.class)) {
            stubHttp(http, "{\"Response\":{\"Images\":[]}}");
            assertThat(manager.searchByText("q")).isEmpty();
        }
    }

    @Test
    void searchByText_宽高缺失_默认为0() {
        String imageJson = "{\"title\":\"t\",\"origPicUrl\":\"http://o\",\"thumbnailUrl\":\"http://th\"}";
        String body = "{\"Response\":{\"Images\":[" + cn.hutool.json.JSONUtil.toJsonStr(imageJson) + "]}}";
        try (MockedStatic<HttpRequest> http = mockStatic(HttpRequest.class)) {
            stubHttp(http, body);

            ImageCandidate c = manager.searchByText("q").get(0);

            assertThat(c.getWidth()).isZero();
            assertThat(c.getHeight()).isZero();
        }
    }

    @Test
    void searchByText_Response缺失_抛业务异常() {
        try (MockedStatic<HttpRequest> http = mockStatic(HttpRequest.class)) {
            stubHttp(http, "{}");

            assertThatThrownBy(() -> manager.searchByText("q"))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("腾讯搜图响应格式异常")
                    .extracting("code").isEqualTo(ErrorCode.OPERATION_ERROR.getCode());
        }
    }

    @Test
    void searchByText_响应Error_抛业务异常含错误码与信息() {
        try (MockedStatic<HttpRequest> http = mockStatic(HttpRequest.class)) {
            stubHttp(http, "{\"Response\":{\"Error\":{\"Code\":\"AuthFailure\",\"Message\":\"bad key\"}}}");

            assertThatThrownBy(() -> manager.searchByText("q"))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("腾讯搜图失败: AuthFailure bad key");
        }
    }
}
