package com.yeyuchunlan.codeloombackend.controller;

import com.yeyuchunlan.codeloombackend.common.BaseResponse;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.model.dto.app.AppBuildRequest;
import com.yeyuchunlan.codeloombackend.model.dto.app.AppDeployRequest;
import com.yeyuchunlan.codeloombackend.model.entity.App;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.vo.BuildStatusVO;
import com.yeyuchunlan.codeloombackend.service.AppBuildService;
import com.yeyuchunlan.codeloombackend.service.AppService;
import com.yeyuchunlan.codeloombackend.service.UserService;
import com.yeyuchunlan.codeloombackend.utils.JsonUtils;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Flux;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AppBuildControllerTest {

    private AppBuildController controller;
    private AppService appService;
    private AppBuildService appBuildService;
    private UserService userService;
    private JsonUtils jsonUtils;
    private HttpServletRequest request;
    private User loginUser;

    @BeforeEach
    void setUp() {
        controller = new AppBuildController();
        appService = mock(AppService.class);
        appBuildService = mock(AppBuildService.class);
        userService = mock(UserService.class);
        jsonUtils = mock(JsonUtils.class);
        ReflectionTestUtils.setField(controller, "appService", appService);
        ReflectionTestUtils.setField(controller, "appBuildService", appBuildService);
        ReflectionTestUtils.setField(controller, "userService", userService);
        ReflectionTestUtils.setField(controller, "jsonUtils", jsonUtils);
        request = new MockHttpServletRequest();
        loginUser = User.builder().id(1L).build();
        when(userService.getLoginUser(request)).thenReturn(loginUser);
    }

    private static App vueApp(long id, long userId) {
        return App.builder().id(id).userId(userId).codeGenType("vue_project").build();
    }

    private static BuildStatusVO status(long appId, String status) {
        BuildStatusVO vo = new BuildStatusVO();
        vo.setAppId(appId);
        vo.setStatus(status);
        return vo;
    }

    private static void assertBizError(Runnable action, ErrorCode code, String messagePart) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining(messagePart)
                .extracting("code").isEqualTo(code.getCode());
    }

    @Test
    void streamBuildStatus_appId非法_抛参数异常() {
        assertBizError(() -> controller.streamBuildStatus(null, request), ErrorCode.PARAMS_ERROR, "应用ID无效");
        assertBizError(() -> controller.streamBuildStatus(0L, request), ErrorCode.PARAMS_ERROR, "应用ID无效");
    }

    @Test
    void streamBuildStatus_应用不存在或非Vue_抛异常() {
        when(appService.getById(5L)).thenReturn(null);
        assertBizError(() -> controller.streamBuildStatus(5L, request), ErrorCode.NOT_FOUND_ERROR, "应用不存在");

        when(appService.getById(5L)).thenReturn(App.builder().id(5L).codeGenType("html").build());
        assertBizError(() -> controller.streamBuildStatus(5L, request), ErrorCode.PARAMS_ERROR, "仅 Vue 项目支持构建");
    }

    @Test
    void streamBuildStatus_成功_输出状态事件流() {
        BuildStatusVO vo = status(5L, "not_built");
        when(appService.getById(5L)).thenReturn(vueApp(5L, 1L));
        when(appBuildService.streamStatus(5L)).thenReturn(Flux.just(vo));
        when(jsonUtils.toJson(vo)).thenReturn("{\"status\":\"not_built\"}");

        List<ServerSentEvent<String>> events = controller.streamBuildStatus(5L, request).collectList().block();

        assertThat(events).hasSize(1);
        assertThat(events.get(0).event()).isEqualTo("status");
        assertThat(events.get(0).data()).isEqualTo("{\"status\":\"not_built\"}");
    }

    @Test
    void getBuildStatus_参数与类型校验_成功返回状态快照() {
        assertBizError(() -> controller.getBuildStatus(null, request), ErrorCode.PARAMS_ERROR, "应用ID无效");
        when(appService.getById(5L)).thenReturn(App.builder().id(5L).codeGenType("html").build());
        assertBizError(() -> controller.getBuildStatus(5L, request), ErrorCode.PARAMS_ERROR, "仅 Vue 项目支持构建");

        BuildStatusVO vo = status(5L, "success");
        when(appService.getById(5L)).thenReturn(vueApp(5L, 1L));
        when(appBuildService.getStatus(5L)).thenReturn(vo);

        BaseResponse<BuildStatusVO> response = controller.getBuildStatus(5L, request);

        assertThat(response.getData()).isSameAs(vo);
        verify(userService, org.mockito.Mockito.atLeastOnce()).getLoginUser(request);
    }

    @Test
    void rebuildApp_参数与权限校验() {
        assertThatThrownBy(() -> controller.rebuildApp(null, request))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
        AppBuildRequest empty = new AppBuildRequest();
        assertBizError(() -> controller.rebuildApp(empty, request), ErrorCode.PARAMS_ERROR, "应用 ID 不能为空");

        AppBuildRequest buildRequest = new AppBuildRequest();
        buildRequest.setAppId(5L);
        when(appService.getById(5L)).thenReturn(vueApp(5L, 2L));
        assertBizError(() -> controller.rebuildApp(buildRequest, request), ErrorCode.NO_AUTH_ERROR, "无权限操作该应用");
    }

    @Test
    void rebuildApp_本人成功_触发构建并返回当前状态() {
        AppBuildRequest buildRequest = new AppBuildRequest();
        buildRequest.setAppId(5L);
        BuildStatusVO vo = status(5L, "building");
        when(appService.getById(5L)).thenReturn(vueApp(5L, 1L));
        when(appBuildService.triggerBuild(5L)).thenReturn(vo);

        BaseResponse<BuildStatusVO> response = controller.rebuildApp(buildRequest, request);

        assertThat(response.getData()).isSameAs(vo);
        verify(appBuildService).triggerBuild(5L);
    }

    @Test
    void deployApp_参数非法_抛参数异常_正常委托() {
        assertThatThrownBy(() -> controller.deployApp(null, request))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
        AppDeployRequest empty = new AppDeployRequest();
        assertBizError(() -> controller.deployApp(empty, request), ErrorCode.PARAMS_ERROR, "应用 ID 不能为空");

        AppDeployRequest deployRequest = new AppDeployRequest();
        deployRequest.setAppId(5L);
        when(appService.deployApp(5L, loginUser)).thenReturn("https://deploy/5/");

        BaseResponse<String> response = controller.deployApp(deployRequest, request);

        assertThat(response.getData()).isEqualTo("https://deploy/5/");
        verify(appService).deployApp(5L, loginUser);
    }
}
