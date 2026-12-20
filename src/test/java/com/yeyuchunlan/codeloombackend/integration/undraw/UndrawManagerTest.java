package com.yeyuchunlan.codeloombackend.integration.undraw;

import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpUtil;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.integration.image.ImageAssetManager;
import com.yeyuchunlan.codeloombackend.model.image.ImageResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UndrawManagerTest {

    private UndrawManager manager;
    private ImageAssetManager assetManager;

    @BeforeEach
    void setUp() {
        manager = new UndrawManager();
        assetManager = mock(ImageAssetManager.class);
        ReflectionTestUtils.setField(manager, "imageAssetManager", assetManager);
    }

    private static HttpResponse response(boolean ok, String body) {
        HttpResponse response = mock(HttpResponse.class);
        when(response.isOk()).thenReturn(ok);
        when(response.body()).thenReturn(body);
        return response;
    }

    private static HttpRequest requestReturning(HttpResponse response) {
        HttpRequest request = mock(HttpRequest.class);
        when(request.timeout(anyInt())).thenReturn(request);
        when(request.execute()).thenReturn(response);
        return request;
    }

    @Test
    void uploadRecolored_替换两种默认配色并上传SVG_完成后清理临时文件() throws Exception {
        String svg = "<svg><path fill=\"#6c63ff\"/><path stroke=\"#FF6584\"/></svg>";
        List<File> uploadedFiles = new ArrayList<>();
        when(assetManager.upload(any(File.class), eq("apps/5/images/illustrations"), eq("svg")))
                .thenAnswer(invocation -> {
                    File file = invocation.getArgument(0);
                    uploadedFiles.add(file);
                    assertThat(Files.readString(file.toPath()))
                            .contains("fill=\"#aabbcc\"")
                            .contains("stroke=\"#aabbcc\"")
                            .doesNotContain("#6c63ff")
                            .doesNotContainIgnoringCase("#ff6584");
                    return "https://cos/illustration.svg";
                });

        HttpRequest request = requestReturning(response(true, svg));
        try (MockedStatic<HttpUtil> http = mockStatic(HttpUtil.class)) {
            http.when(() -> HttpUtil.createGet("https://svg/url")).thenReturn(request);

            String url = manager.uploadRecolored("https://svg/url", "#aabbcc", 5L);

            assertThat(url).isEqualTo("https://cos/illustration.svg");
        }
        assertThat(uploadedFiles).hasSize(1);
        assertThat(uploadedFiles.get(0)).doesNotExist();
    }

    @Test
    void uploadRecolored_下载失败_抛操作异常() {
        HttpRequest request = requestReturning(response(false, ""));
        try (MockedStatic<HttpUtil> http = mockStatic(HttpUtil.class)) {
            http.when(() -> HttpUtil.createGet("https://svg/url")).thenReturn(request);

            assertThatThrownBy(() -> manager.uploadRecolored("https://svg/url", "#000000", 5L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("插画下载失败")
                    .extracting("code").isEqualTo(ErrorCode.OPERATION_ERROR.getCode());
        }
    }

    @Test
    void search_提取构建号并解析插画结果_限制数量() {
        String searchBody = "{\"pageProps\":{\"initialResults\":["
                + "{\"title\":\"T1\",\"media\":\"https://m1\"},"
                + "{\"title\":\"T2\",\"media\":\"https://m2\"}]}}";
        List<String> urls = new ArrayList<>();
        try (MockedStatic<HttpUtil> http = mockStatic(HttpUtil.class)) {
            http.when(() -> HttpUtil.createGet(anyString())).thenAnswer(invocation -> {
                String url = invocation.getArgument(0);
                urls.add(url);
                if (url.equals("https://undraw.co/illustrations")) {
                    return requestReturning(response(true, "<script>{\"buildId\":\"build123\"}</script>"));
                }
                return requestReturning(response(true, searchBody));
            });

            List<ImageResult> results = manager.search("猫咪", 1);

            assertThat(results).hasSize(1);
            assertThat(results.get(0).getTitle()).isEqualTo("T1");
            assertThat(results.get(0).getUrl()).isEqualTo("https://m1");
            assertThat(results.get(0).getOrientation()).isEqualTo("unknown");
            assertThat(urls).hasSize(2);
            assertThat(urls.get(1)).startsWith("https://undraw.co/_next/data/build123/search/")
                    .contains(".json?term=");
        }
    }

    @Test
    void search_构建号失效_刷新后重试成功() {
        String searchBody = "{\"pageProps\":{\"initialResults\":[{\"title\":\"T1\",\"media\":\"https://m1\"}]}}";
        List<String> urls = new ArrayList<>();
        try (MockedStatic<HttpUtil> http = mockStatic(HttpUtil.class)) {
            http.when(() -> HttpUtil.createGet(anyString())).thenAnswer(invocation -> {
                String url = invocation.getArgument(0);
                urls.add(url);
                if (url.equals("https://undraw.co/illustrations")) {
                    String buildId = urls.size() == 1 ? "bad" : "good";
                    return requestReturning(response(true, "\"buildId\":\"" + buildId + "\""));
                }
                if (url.contains("/bad/")) {
                    return requestReturning(response(false, ""));
                }
                return requestReturning(response(true, searchBody));
            });

            List<ImageResult> results = manager.search("cat", 3);

            assertThat(results).hasSize(1);
            assertThat(urls).hasSize(4);
            assertThat(urls.get(1)).contains("/bad/");
            assertThat(urls.get(3)).contains("/good/");
        }
    }

    @Test
    void search_重试仍失败_抛操作异常() {
        try (MockedStatic<HttpUtil> http = mockStatic(HttpUtil.class)) {
            http.when(() -> HttpUtil.createGet(anyString())).thenAnswer(invocation -> {
                String url = invocation.getArgument(0);
                if (url.equals("https://undraw.co/illustrations")) {
                    return requestReturning(response(true, "\"buildId\":\"bad\""));
                }
                return requestReturning(response(false, ""));
            });

            assertThatThrownBy(() -> manager.search("cat", 3))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("unDraw 插画搜索失败，请稍后重试");
        }
    }

    @Test
    void search_结果为空_返回空列表() {
        try (MockedStatic<HttpUtil> http = mockStatic(HttpUtil.class)) {
            http.when(() -> HttpUtil.createGet(anyString())).thenAnswer(invocation -> {
                String url = invocation.getArgument(0);
                if (url.equals("https://undraw.co/illustrations")) {
                    return requestReturning(response(true, "\"buildId\":\"b\""));
                }
                return requestReturning(response(true, "{\"pageProps\":{\"initialResults\":[]}}"));
            });

            assertThat(manager.search("cat", 3)).isEmpty();
        }
    }

    @Test
    void search_首页无法解析构建号_重试后仍失败抛搜索失败() {
        HttpRequest request = requestReturning(response(true, "no build id"));
        try (MockedStatic<HttpUtil> http = mockStatic(HttpUtil.class)) {
            http.when(() -> HttpUtil.createGet("https://undraw.co/illustrations")).thenReturn(request);

            assertThatThrownBy(() -> manager.search("cat", 3))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("unDraw 插画搜索失败，请稍后重试");
            http.verify(() -> HttpUtil.createGet("https://undraw.co/illustrations"),
                    org.mockito.Mockito.times(2));
        }
    }
}
