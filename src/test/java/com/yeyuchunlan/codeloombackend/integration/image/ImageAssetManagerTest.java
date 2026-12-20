package com.yeyuchunlan.codeloombackend.integration.image;

import cn.hutool.http.HttpUtil;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.integration.cos.CosManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ImageAssetManagerTest {

    private ImageAssetManager manager;
    private CosManager cosManager;

    @BeforeEach
    void setUp() {
        manager = new ImageAssetManager();
        cosManager = mock(CosManager.class);
        ReflectionTestUtils.setField(manager, "cosManager", cosManager);
    }

    private static void stubDownload(MockedStatic<HttpUtil> http, List<File> downloadedFiles) {
        http.when(() -> HttpUtil.downloadFile(anyString(), any(File.class), anyInt()))
                .thenAnswer(invocation -> {
                    File file = invocation.getArgument(1);
                    if (file.getParentFile() != null) {
                        file.getParentFile().mkdirs();
                    }
                    Files.writeString(file.toPath(), "data");
                    downloadedFiles.add(file);
                    return 4L;
                });
    }

    @Test
    void upload_成功_规范化basePath并生成UUID文件名() {
        File file = new File("a.png");
        when(cosManager.uploadFile(anyString(), eq(file))).thenReturn("https://cos/x.png");

        String url = manager.upload(file, "/apps/1/images/photos/", "png");

        assertThat(url).isEqualTo("https://cos/x.png");
        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(cosManager).uploadFile(keyCaptor.capture(), eq(file));
        String key = keyCaptor.getValue();
        assertThat(key).startsWith("apps/1/images/photos/").endsWith(".png");
        assertThat(key).doesNotContain("//").doesNotStartWith("/");
        assertThat(key).matches("apps/1/images/photos/[a-f0-9]{32}\\.png");
    }

    @Test
    void upload_路径含反斜杠_转为斜杠() {
        File file = new File("a.png");
        when(cosManager.uploadFile(anyString(), eq(file))).thenReturn("https://cos/x");

        manager.upload(file, "apps\\1\\images", "png");

        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(cosManager).uploadFile(keyCaptor.capture(), eq(file));
        assertThat(keyCaptor.getValue()).startsWith("apps/1/images/");
    }

    @Test
    void upload_对象存储返回空_抛操作异常() {
        File file = new File("a.png");
        when(cosManager.uploadFile(anyString(), eq(file))).thenReturn(null);

        assertThatThrownBy(() -> manager.upload(file, "apps/1", "png"))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.OPERATION_ERROR.getCode());
    }

    @Test
    void upload_对象存储返回空白_抛操作异常() {
        File file = new File("a.png");
        when(cosManager.uploadFile(anyString(), eq(file))).thenReturn("   ");

        assertThatThrownBy(() -> manager.upload(file, "apps/1", "png"))
                .isInstanceOf(BusinessException.class)
                .hasMessage("图片上传对象存储失败");
    }

    @Test
    void fetchAndUpload_空地址_抛参数异常() {
        assertThatThrownBy(() -> manager.fetchAndUpload("  ", 1L, "photos"))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
    }

    @Test
    void fetchAndUpload_按URL后缀转存_忽略查询参数并小写_完成后删除临时文件() {
        List<File> files = new ArrayList<>();
        when(cosManager.uploadFile(anyString(), any(File.class))).thenReturn("https://cos/uploaded.png");
        try (MockedStatic<HttpUtil> http = mockStatic(HttpUtil.class)) {
            stubDownload(http, files);

            String url = manager.fetchAndUpload("https://cdn.example.com/a/b.PNG?sign=1", 5L, "photos");

            assertThat(url).isEqualTo("https://cos/uploaded.png");
            ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
            verify(cosManager).uploadFile(keyCaptor.capture(), any(File.class));
            assertThat(keyCaptor.getValue()).startsWith("apps/5/images/photos/").endsWith(".png");
            assertThat(files).hasSize(1);
            assertThat(files.get(0)).doesNotExist();
        }
    }

    @Test
    void fetchAndUpload_无法识别后缀_默认按jpg处理() {
        List<File> files = new ArrayList<>();
        when(cosManager.uploadFile(anyString(), any(File.class))).thenReturn("https://cos/x");
        try (MockedStatic<HttpUtil> http = mockStatic(HttpUtil.class)) {
            stubDownload(http, files);

            manager.fetchAndUpload("https://cdn/a", 5L, "photos");
            manager.fetchAndUpload("https://cdn/a.toolongext", 5L, "photos");
            manager.fetchAndUpload("https://cdn/a.weird-ext", 5L, "photos");
        }

        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(cosManager, org.mockito.Mockito.times(3)).uploadFile(keyCaptor.capture(), any(File.class));
        assertThat(keyCaptor.getAllValues()).allSatisfy(key -> assertThat(key).endsWith(".jpg"));
    }

    @Test
    void fetchAndUpload_下载异常_不调用上传并抛出() {
        try (MockedStatic<HttpUtil> http = mockStatic(HttpUtil.class)) {
            http.when(() -> HttpUtil.downloadFile(anyString(), any(File.class), anyInt()))
                    .thenThrow(new RuntimeException("download failed"));

            assertThatThrownBy(() -> manager.fetchAndUpload("https://cdn/a.png", 5L, "photos"))
                    .isInstanceOf(RuntimeException.class)
                    .hasMessage("download failed");
        }
        verify(cosManager, never()).uploadFile(anyString(), any(File.class));
    }
}
