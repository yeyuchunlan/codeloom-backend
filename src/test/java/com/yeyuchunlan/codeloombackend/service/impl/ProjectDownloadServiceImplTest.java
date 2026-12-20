package com.yeyuchunlan.codeloombackend.service.impl;

import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProjectDownloadServiceImplTest {

    @TempDir
    Path tempDir;

    private final ProjectDownloadServiceImpl service = new ProjectDownloadServiceImpl();

    private static void assertBizError(Runnable action, ErrorCode code, String messagePart) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining(messagePart)
                .extracting("code").isEqualTo(code.getCode());
    }

    private Path touch(String relative) throws IOException {
        Path file = tempDir.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, "content");
        return file;
    }

    private static List<String> zipEntries(byte[] bytes) throws IOException {
        List<String> names = new ArrayList<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (!entry.isDirectory()) {
                    names.add(entry.getName());
                }
            }
        }
        return names;
    }

    @Test
    void 参数校验_空路径空文件名或目录不存在_抛出对应异常() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        assertBizError(() -> service.downloadProjectAsZip(" ", "app", response),
                ErrorCode.PARAMS_ERROR, "项目路径不能为空");
        assertBizError(() -> service.downloadProjectAsZip(tempDir.toString(), " ", response),
                ErrorCode.PARAMS_ERROR, "下载文件名不能为空");
        assertBizError(() -> service.downloadProjectAsZip(tempDir.resolve("missing").toString(), "app", response),
                ErrorCode.NOT_FOUND_ERROR, "项目目录不存在");
        Path file = tempDir.resolve("file.txt");
        try {
            Files.writeString(file, "x");
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        assertBizError(() -> service.downloadProjectAsZip(file.toString(), "app", response),
                ErrorCode.PARAMS_ERROR, "指定路径不是目录");
    }

    @Test
    void 打包成功_设置响应头并过滤忽略目录与扩展名() throws IOException {
        touch("index.html");
        touch("style.css");
        touch("sub/script.js");
        touch("node_modules/a.js");
        touch("dist/x.js");
        touch("build/y.js");
        touch(".git/config");
        touch(".env");
        touch("debug.log");
        touch("temp.tmp");
        touch("cache.cache");
        touch("target/classes/A.class");
        touch(".idea/workspace.xml");
        MockHttpServletResponse response = new MockHttpServletResponse();

        service.downloadProjectAsZip(tempDir.toString(), "myapp", response);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentType()).isEqualTo("application/zip");
        assertThat(response.getHeader("Content-Disposition")).isEqualTo("attachment; filename=\"myapp.zip\"");
        List<String> entries = zipEntries(response.getContentAsByteArray());
        assertThat(entries).anyMatch(name -> name.endsWith("index.html"));
        assertThat(entries).anyMatch(name -> name.endsWith("style.css"));
        assertThat(entries).anyMatch(name -> name.endsWith("sub/script.js"));
        assertThat(entries).noneMatch(name -> name.contains("node_modules")
                || name.contains("dist/") || name.contains("build/") || name.contains(".git/")
                || name.contains("target/") || name.contains(".idea/")
                || name.endsWith(".env") || name.endsWith(".log")
                || name.endsWith(".tmp") || name.endsWith(".cache"));
    }

    @Test
    void 空项目目录_生成合法空压缩包() throws IOException {
        MockHttpServletResponse response = new MockHttpServletResponse();

        service.downloadProjectAsZip(tempDir.toString(), "empty", response);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(zipEntries(response.getContentAsByteArray())).isEmpty();
    }
}
