package com.yeyuchunlan.codeloombackend.integration.pixabay;

import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpUtil;
import com.yeyuchunlan.codeloombackend.model.image.ImageResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class PixabayManagerTest {

    private PixabayManager manager;

    @BeforeEach
    void setUp() {
        manager = new PixabayManager();
        PixabayConfig config = new PixabayConfig();
        config.setApiKey("KEY123");
        ReflectionTestUtils.setField(manager, "pixabayConfig", config);
    }

    private static AtomicReference<String> stubHttp(MockedStatic<HttpUtil> http, String body) {
        AtomicReference<String> url = new AtomicReference<>();
        HttpRequest request = mock(HttpRequest.class);
        when(request.timeout(anyInt())).thenReturn(request);
        HttpResponse response = mock(HttpResponse.class);
        when(response.body()).thenReturn(body);
        when(request.execute()).thenReturn(response);
        http.when(() -> HttpUtil.createGet(org.mockito.ArgumentMatchers.anyString())).thenAnswer(invocation -> {
            url.set(invocation.getArgument(0));
            return request;
        });
        return url;
    }

    @Test
    void searchPhotos_构造请求参数并解析结果() {
        String body = "{\"hits\":["
                + "{\"tags\":\"coffee, shop\",\"largeImageURL\":\"https://img/large.jpg\",\"webformatURL\":\"https://img/web.jpg\"},"
                + "{\"tags\":\"second\",\"webformatURL\":\"https://img/web2.jpg\"},"
                + "{\"tags\":\"third\",\"largeImageURL\":\"https://img/large3.jpg\"}]}";
        try (MockedStatic<HttpUtil> http = mockStatic(HttpUtil.class)) {
            AtomicReference<String> url = stubHttp(http, body);

            List<ImageResult> results = manager.searchPhotos("coffee shop", 2, "photo");

            assertThat(results).hasSize(2);
            assertThat(results.get(0).getTitle()).isEqualTo("coffee, shop");
            assertThat(results.get(0).getUrl()).isEqualTo("https://img/large.jpg");
            assertThat(results.get(0).getOrientation()).isEqualTo("unknown");
            assertThat(results.get(1).getUrl()).isEqualTo("https://img/web2.jpg");
            assertThat(url.get())
                    .startsWith("https://pixabay.com/api/?key=KEY123&q=coffee%20shop&image_type=photo&per_page=3&safesearch=true");
        }
    }

    @Test
    void searchPhotos_未知图片类型_按all请求() {
        try (MockedStatic<HttpUtil> http = mockStatic(HttpUtil.class)) {
            AtomicReference<String> url = stubHttp(http, "{}");

            manager.searchPhotos("q", 3, "gif");

            assertThat(url.get()).contains("image_type=all");
        }
    }

    @Test
    void searchPhotos_perPage小于3_请求3条但只返回请求条数() {
        String body = "{\"hits\":["
                + "{\"tags\":\"a\",\"largeImageURL\":\"u1\"},"
                + "{\"tags\":\"b\",\"largeImageURL\":\"u2\"},"
                + "{\"tags\":\"c\",\"largeImageURL\":\"u3\"}]}";
        try (MockedStatic<HttpUtil> http = mockStatic(HttpUtil.class)) {
            AtomicReference<String> url = stubHttp(http, body);

            List<ImageResult> results = manager.searchPhotos("q", 1, "photo");

            assertThat(url.get()).contains("per_page=3");
            assertThat(results).hasSize(1);
        }
    }

    @Test
    void searchPhotos_无hits_返回空列表() {
        try (MockedStatic<HttpUtil> http = mockStatic(HttpUtil.class)) {
            stubHttp(http, "{}");

            assertThat(manager.searchPhotos("q", 3, "photo")).isEmpty();
        }
    }
}
