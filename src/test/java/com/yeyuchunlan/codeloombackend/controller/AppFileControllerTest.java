package com.yeyuchunlan.codeloombackend.controller;

import cn.hutool.core.io.FileUtil;
import com.yeyuchunlan.codeloombackend.common.BaseResponse;
import com.yeyuchunlan.codeloombackend.constant.UserConstant;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.generation.project.AppProjectContext;
import com.yeyuchunlan.codeloombackend.model.entity.App;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import com.yeyuchunlan.codeloombackend.service.AppService;
import com.yeyuchunlan.codeloombackend.service.ProjectDownloadService;
import com.yeyuchunlan.codeloombackend.service.UserService;
import com.yeyuchunlan.codeloombackend.utils.ProjectFileScanner;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AppFileControllerTest {

    private static final long APP_ID = 840001L;

    private AppFileController controller;
    private AppService appService;
    private UserService userService;
    private ProjectDownloadService projectDownloadService;
    private HttpServletRequest request;
    private Path root;

    @BeforeEach
    void setUp() {
        controller = new AppFileController();
        appService = mock(AppService.class);
        userService = mock(UserService.class);
        projectDownloadService = mock(ProjectDownloadService.class);
        ReflectionTestUtils.setField(controller, "appService", appService);
        ReflectionTestUtils.setField(controller, "userService", userService);
        ReflectionTestUtils.setField(controller, "projectDownloadService", projectDownloadService);
        request = new MockHttpServletRequest();
        root = AppProjectContext.of(APP_ID, CodeGenTypeEnum.VUE_PROJECT).projectRoot();
        FileUtil.del(root.toFile());
        when(appService.getById(APP_ID)).thenReturn(
                App.builder().id(APP_ID).userId(1L).codeGenType("vue_project").build());
        when(userService.getLoginUser(request)).thenReturn(User.builder().id(1L).build());
    }

    @AfterEach
    void tearDown() {
        FileUtil.del(root.toFile());
    }

    private Path touch(String relative, String content) throws IOException {
        Path file = root.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
        return file;
    }

    private static void assertBizError(Runnable action, ErrorCode code, String messagePart) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining(messagePart)
                .extracting("code").isEqualTo(code.getCode());
    }

    @Test
    void getFileTree_应用ID非法或不存在或无权访问() {
        assertBizError(() -> controller.getFileTree(null, request), ErrorCode.PARAMS_ERROR, "应用ID无效");
        assertBizError(() -> controller.getFileTree(0L, request), ErrorCode.PARAMS_ERROR, "应用ID无效");

        when(appService.getById(APP_ID)).thenReturn(null);
        assertBizError(() -> controller.getFileTree(APP_ID, request), ErrorCode.NOT_FOUND_ERROR, "应用不存在");

        when(appService.getById(APP_ID)).thenReturn(
                App.builder().id(APP_ID).userId(2L).codeGenType("vue_project").build());
        when(userService.getLoginUser(request)).thenReturn(
                User.builder().id(1L).userRole(UserConstant.DEFAULT_ROLE).build());
        assertBizError(() -> controller.getFileTree(APP_ID, request), ErrorCode.NO_AUTH_ERROR, "无权访问该应用文件");
    }

    @Test
    void getFileTree_管理员可访问他人应用() {
        when(appService.getById(APP_ID)).thenReturn(
                App.builder().id(APP_ID).userId(2L).codeGenType("vue_project").build());
        when(userService.getLoginUser(request)).thenReturn(
                User.builder().id(1L).userRole(UserConstant.ADMIN_ROLE).build());

        BaseResponse<List<ProjectFileScanner.FileNode>> response = controller.getFileTree(APP_ID, request);

        assertThat(response.getData()).isEmpty();
    }

    @Test
    void getFileTree_代码目录不存在_返回空列表() {
        BaseResponse<List<ProjectFileScanner.FileNode>> response = controller.getFileTree(APP_ID, request);

        assertThat(response.getData()).isEmpty();
    }

    @Test
    void getFileTree_返回目录树() throws IOException {
        touch("src/App.vue", "x");
        touch("index.html", "x");

        BaseResponse<List<ProjectFileScanner.FileNode>> response = controller.getFileTree(APP_ID, request);

        assertThat(response.getData()).extracting(ProjectFileScanner.FileNode::getName)
                .containsExactly("src", "index.html");
    }

    @Test
    void getFileContent_非法路径_抛参数异常() throws IOException {
        Files.createDirectories(root);
        for (String badPath : List.of("", "  ", "/etc/passwd", "../secret.txt", "a/../../b.txt", "C:/Windows/x")) {
            assertBizError(() -> controller.getFileContent(APP_ID, badPath, request),
                    ErrorCode.PARAMS_ERROR, "非法文件路径");
        }
        assertBizError(() -> controller.getFileContent(APP_ID, null, request),
                ErrorCode.PARAMS_ERROR, "非法文件路径");
    }

    @Test
    void getFileContent_代码目录不存在_抛未找到() {
        assertBizError(() -> controller.getFileContent(APP_ID, "a.txt", request),
                ErrorCode.NOT_FOUND_ERROR, "应用代码不存在");
    }

    @Test
    void getFileContent_文件不存在或路径是目录_抛未找到() throws IOException {
        Files.createDirectories(root.resolve("dir"));

        assertBizError(() -> controller.getFileContent(APP_ID, "missing.txt", request),
                ErrorCode.NOT_FOUND_ERROR, "文件不存在");
        assertBizError(() -> controller.getFileContent(APP_ID, "dir", request),
                ErrorCode.NOT_FOUND_ERROR, "文件不存在");
    }

    @Test
    void getFileContent_二进制文件_拒绝预览() throws IOException {
        Files.createDirectories(root);
        Files.write(root.resolve("bin.dat"), new byte[]{1, 0, 2});

        assertBizError(() -> controller.getFileContent(APP_ID, "bin.dat", request),
                ErrorCode.PARAMS_ERROR, "二进制文件不支持预览");
    }

    @Test
    void getFileContent_文件过大_拒绝预览() throws IOException {
        Files.createDirectories(root);
        Files.write(root.resolve("big.txt"), new byte[512 * 1024 + 1]);

        assertBizError(() -> controller.getFileContent(APP_ID, "big.txt", request),
                ErrorCode.PARAMS_ERROR, "文件过大，无法预览");
    }

    @Test
    void getFileContent_成功_返回相对路径大小与内容() throws IOException {
        touch("sub/a.txt", "hello");

        BaseResponse<AppFileController.FileContent> response =
                controller.getFileContent(APP_ID, "sub\\a.txt", request);

        assertThat(response.getData().getPath()).isEqualTo("sub/a.txt");
        assertThat(response.getData().getSize()).isEqualTo(5L);
        assertThat(response.getData().getContent()).isEqualTo("hello");
    }

    @Test
    void downloadAppCode_参数与权限校验() {
        assertBizError(() -> controller.downloadAppCode(null, request, new MockHttpServletResponse()),
                ErrorCode.PARAMS_ERROR, "应用ID无效");
        when(appService.getById(APP_ID)).thenReturn(null);
        assertBizError(() -> controller.downloadAppCode(APP_ID, request, new MockHttpServletResponse()),
                ErrorCode.NOT_FOUND_ERROR, "应用不存在");

        when(appService.getById(APP_ID)).thenReturn(
                App.builder().id(APP_ID).userId(2L).codeGenType("vue_project").build());
        assertBizError(() -> controller.downloadAppCode(APP_ID, request, new MockHttpServletResponse()),
                ErrorCode.NO_AUTH_ERROR, "无权限下载该应用代码");
    }

    @Test
    void downloadAppCode_不支持的类型或代码目录不存在() {
        when(appService.getById(APP_ID)).thenReturn(
                App.builder().id(APP_ID).userId(1L).codeGenType("unknown").build());
        assertBizError(() -> controller.downloadAppCode(APP_ID, request, new MockHttpServletResponse()),
                ErrorCode.SYSTEM_ERROR, "不支持的代码生成类型");

        when(appService.getById(APP_ID)).thenReturn(
                App.builder().id(APP_ID).userId(1L).codeGenType("vue_project").build());
        assertBizError(() -> controller.downloadAppCode(APP_ID, request, new MockHttpServletResponse()),
                ErrorCode.NOT_FOUND_ERROR, "应用代码不存在");
        verify(projectDownloadService, never()).downloadProjectAsZip(any(), any(), any());
    }

    @Test
    void downloadAppCode_成功_调用下载服务() throws IOException {
        Files.createDirectories(root);
        HttpServletResponse response = new MockHttpServletResponse();

        controller.downloadAppCode(APP_ID, request, response);

        verify(projectDownloadService).downloadProjectAsZip(
                eq(root.toFile().getPath()), eq(String.valueOf(APP_ID)), eq(response));
    }
}
