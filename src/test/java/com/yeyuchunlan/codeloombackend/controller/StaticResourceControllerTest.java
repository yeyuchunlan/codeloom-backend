package com.yeyuchunlan.codeloombackend.controller;

import cn.hutool.core.io.FileUtil;
import com.yeyuchunlan.codeloombackend.constant.AppConstant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.servlet.HandlerMapping;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class StaticResourceControllerTest {

    private final StaticResourceController controller = new StaticResourceController();
    private String previewDir;
    private Path dir;

    @BeforeEach
    void setUp() throws IOException {
        previewDir = "test_static_" + System.nanoTime();
        dir = Path.of(AppConstant.CODE_OUTPUT_ROOT_DIR, previewDir);
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("index.html"), "<h1>ok</h1>");
        Files.writeString(dir.resolve("a.css"), "body{}");
        Files.writeString(dir.resolve("b.js"), "console.log(1)");
        Files.writeString(dir.resolve("c.png"), "png");
        Files.writeString(dir.resolve("d.jpg"), "jpg");
        Files.writeString(dir.resolve("e.bin"), "bin");
    }

    @AfterEach
    void tearDown() {
        FileUtil.del(dir.toFile());
    }

    private MockHttpServletRequest requestFor(String resourcePath) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(HandlerMapping.PATH_WITHIN_HANDLER_MAPPING_ATTRIBUTE, resourcePath);
        request.setRequestURI("/api/static/" + previewDir);
        return request;
    }

    @Test
    void 目录访问缺少结尾斜杠_永久重定向并补斜杠() {
        ResponseEntity<Resource> response = controller.serveStaticResource(
                previewDir, requestFor("/static/" + previewDir));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.MOVED_PERMANENTLY);
        assertThat(response.getHeaders().getFirst("Location")).isEqualTo("/api/static/" + previewDir + "/");
        assertThat(response.getBody()).isNull();
    }

    @Test
    void 目录访问带结尾斜杠_返回index_html() throws IOException {
        ResponseEntity<Resource> response = controller.serveStaticResource(
                previewDir, requestFor("/static/" + previewDir + "/"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getContentType().toString()).isEqualTo("text/html;charset=UTF-8");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getContentAsString(java.nio.charset.StandardCharsets.UTF_8))
                .isEqualTo("<h1>ok</h1>");
    }

    @Test
    void 按扩展名返回对应ContentType() {
        assertThat(contentType("/static/" + previewDir + "/a.css")).isEqualTo("text/css;charset=UTF-8");
        assertThat(contentType("/static/" + previewDir + "/b.js")).isEqualTo("application/javascript;charset=UTF-8");
        assertThat(contentType("/static/" + previewDir + "/c.png")).isEqualTo("image/png");
        assertThat(contentType("/static/" + previewDir + "/d.jpg")).isEqualTo("image/jpeg");
        assertThat(contentType("/static/" + previewDir + "/e.bin")).isEqualTo("application/octet-stream");
    }

    private String contentType(String resourcePath) {
        ResponseEntity<Resource> response = controller.serveStaticResource(previewDir, requestFor(resourcePath));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getHeaders().getContentType().toString();
    }

    @Test
    void 文件不存在_返回404() {
        ResponseEntity<Resource> response = controller.serveStaticResource(
                previewDir, requestFor("/static/" + previewDir + "/missing.html"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).isNull();
    }

    @Test
    void 路径属性缺失_异常返回500() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/api/static/" + previewDir);

        ResponseEntity<Resource> response = controller.serveStaticResource(previewDir, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    }
}
