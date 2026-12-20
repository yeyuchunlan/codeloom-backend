package com.yeyuchunlan.codeloombackend.service.impl;

import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.integration.cos.CosManager;
import com.yeyuchunlan.codeloombackend.integration.screenshot.WebScreenshotManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ScreenshotServiceImplTest {

    @TempDir
    Path tempDir;

    private ScreenshotServiceImpl service;
    private CosManager cosManager;
    private WebScreenshotManager webScreenshotManager;

    @BeforeEach
    void setUp() {
        service = new ScreenshotServiceImpl();
        cosManager = mock(CosManager.class);
        webScreenshotManager = mock(WebScreenshotManager.class);
        ReflectionTestUtils.setField(service, "cosManager", cosManager);
        ReflectionTestUtils.setField(service, "webScreenshotManager", webScreenshotManager);
    }

    private Path createScreenshotFile(String dirName) throws Exception {
        Path dir = tempDir.resolve(dirName);
        Files.createDirectories(dir);
        Path file = dir.resolve("shot.png");
        Files.write(file, new byte[]{1, 2, 3});
        return file;
    }

    @Test
    void 空URL_抛参数异常() {
        assertThatThrownBy(() -> service.generateAndUploadScreenshot("  ", 5L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("网页URL不能为空")
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
    }

    @Test
    void 本地截图失败_抛操作异常() {
        when(webScreenshotManager.saveWebPageScreenshot("https://a.com")).thenReturn(null);

        assertThatThrownBy(() -> service.generateAndUploadScreenshot("https://a.com", 5L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("本地截图生成失败")
                .extracting("code").isEqualTo(ErrorCode.OPERATION_ERROR.getCode());
        verify(cosManager, never()).uploadFile(anyString(), any(File.class));
    }

    @Test
    void 本地截图路径空白_抛操作异常() {
        when(webScreenshotManager.saveWebPageScreenshot("https://a.com")).thenReturn("   ");

        assertThatThrownBy(() -> service.generateAndUploadScreenshot("https://a.com", 5L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("本地截图生成失败");
    }

    @Test
    void 截图文件不存在_上传失败抛操作异常() {
        Path missing = tempDir.resolve("missing.png");
        when(webScreenshotManager.saveWebPageScreenshot("https://a.com")).thenReturn(missing.toString());

        assertThatThrownBy(() -> service.generateAndUploadScreenshot("https://a.com", 5L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("截图上传对象存储失败");
        verify(cosManager, never()).uploadFile(anyString(), any(File.class));
    }

    @Test
    void 成功_按appId生成对象键上传并清理临时目录() throws Exception {
        Path file = createScreenshotFile("shot-ok");
        when(webScreenshotManager.saveWebPageScreenshot("https://a.com")).thenReturn(file.toString());
        when(cosManager.uploadFile(anyString(), eq(file.toFile()))).thenReturn("https://cos/cover.jpg");

        String url = service.generateAndUploadScreenshot("https://a.com", 5L);

        assertThat(url).isEqualTo("https://cos/cover.jpg");
        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(cosManager).uploadFile(keyCaptor.capture(), eq(file.toFile()));
        assertThat(keyCaptor.getValue()).matches("apps/5/cover/[a-f0-9]{32}\\.jpg");
        assertThat(file.getParent()).doesNotExist();
    }

    @Test
    void 上传返回空_抛操作异常并清理临时目录() throws Exception {
        Path file = createScreenshotFile("shot-null");
        when(webScreenshotManager.saveWebPageScreenshot("https://a.com")).thenReturn(file.toString());
        when(cosManager.uploadFile(anyString(), any(File.class))).thenReturn(null);

        assertThatThrownBy(() -> service.generateAndUploadScreenshot("https://a.com", 5L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("截图上传对象存储失败");
        assertThat(file.getParent()).doesNotExist();
    }

    @Test
    void 上传抛异常_原样抛出并清理临时目录() throws Exception {
        Path file = createScreenshotFile("shot-error");
        when(webScreenshotManager.saveWebPageScreenshot("https://a.com")).thenReturn(file.toString());
        when(cosManager.uploadFile(anyString(), any(File.class))).thenThrow(new RuntimeException("cos down"));

        assertThatThrownBy(() -> service.generateAndUploadScreenshot("https://a.com", 5L))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("cos down");
        assertThat(file.getParent()).doesNotExist();
    }
}
