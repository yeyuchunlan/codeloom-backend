package com.yeyuchunlan.codeloombackend.controller;

import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.model.dto.app.AppChatCancelRequest;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.service.AppChatService;
import com.yeyuchunlan.codeloombackend.service.UserService;
import com.yeyuchunlan.codeloombackend.utils.JsonUtils;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AppChatControllerTest {

    private AppChatController controller;
    private UserService userService;
    private AppChatService appChatService;
    private JsonUtils jsonUtils;
    private HttpServletRequest request;
    private User loginUser;

    @BeforeEach
    void setUp() {
        controller = new AppChatController();
        userService = mock(UserService.class);
        appChatService = mock(AppChatService.class);
        jsonUtils = mock(JsonUtils.class);
        ReflectionTestUtils.setField(controller, "userService", userService);
        ReflectionTestUtils.setField(controller, "appChatService", appChatService);
        ReflectionTestUtils.setField(controller, "jsonUtils", jsonUtils);
        request = new MockHttpServletRequest();
        loginUser = User.builder().id(1L).build();
        when(userService.getLoginUser(request)).thenReturn(loginUser);
        when(jsonUtils.toJson(any())).thenAnswer(invocation -> JSONUtil.toJsonStr((Object) invocation.getArgument(0)));
    }

    @Test
    void chatToGenCode_参数非法_抛参数异常() {
        assertThatThrownBy(() -> controller.chatToGenCode(null, "hi", request))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
        assertThatThrownBy(() -> controller.chatToGenCode(0L, "hi", request))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
        assertThatThrownBy(() -> controller.chatToGenCode(5L, "  ", request))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
    }

    @Test
    void chatToGenCode_正常_包装数据事件并在末尾发送done() {
        when(appChatService.chatToGenCode(5L, "hi", loginUser)).thenReturn(Flux.just("a", "b"));

        List<ServerSentEvent<String>> events = controller.chatToGenCode(5L, "hi", request)
                .collectList().block();

        assertThat(events).hasSize(3);
        assertThat(JSONUtil.parseObj(events.get(0).data()).getStr("d")).isEqualTo("a");
        assertThat(JSONUtil.parseObj(events.get(1).data()).getStr("d")).isEqualTo("b");
        assertThat(events.get(2).event()).isEqualTo("done");
        assertThat(events.get(2).data()).isEmpty();
    }

    @Test
    void chatToGenCode_业务异常流_发送business_error与done帧() {
        when(appChatService.chatToGenCode(5L, "hi", loginUser))
                .thenReturn(Flux.error(new BusinessException(ErrorCode.NO_AUTH_ERROR, "无权限")));

        List<ServerSentEvent<String>> events = controller.chatToGenCode(5L, "hi", request)
                .collectList().block();

        assertThat(events).hasSize(2);
        assertThat(events.get(0).event()).isEqualTo("business-error");
        assertThat(events.get(1).event()).isEqualTo("done");
        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(jsonUtils).toJson(captor.capture());
        assertThat(captor.getValue()).containsEntry("error", true)
                .containsEntry("code", ErrorCode.NO_AUTH_ERROR.getCode())
                .containsEntry("message", "无权限");
    }

    @Test
    void chatToGenCode_未知异常流_包装为生成失败消息() {
        when(appChatService.chatToGenCode(5L, "hi", loginUser))
                .thenReturn(Flux.error(new RuntimeException("boom")));

        List<ServerSentEvent<String>> events = controller.chatToGenCode(5L, "hi", request)
                .collectList().block();

        assertThat(events).hasSize(2);
        assertThat(events.get(0).event()).isEqualTo("business-error");
        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(jsonUtils).toJson(captor.capture());
        assertThat(captor.getValue()).containsEntry("code", ErrorCode.SYSTEM_ERROR.getCode())
                .containsEntry("message", "生成失败: boom");
    }

    @Test
    void chatToGenCode_未知异常无消息_使用未知错误文案() {
        when(appChatService.chatToGenCode(5L, "hi", loginUser))
                .thenReturn(Flux.error(new RuntimeException()));

        controller.chatToGenCode(5L, "hi", request).collectList().block();

        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(jsonUtils).toJson(captor.capture());
        assertThat(captor.getValue()).containsEntry("message", "生成失败: 未知错误");
    }

    @Test
    void cancelChatToGenCode_请求非法_抛参数异常() {
        assertThatThrownBy(() -> controller.cancelChatToGenCode(null, request))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
        assertThatThrownBy(() -> controller.cancelChatToGenCode(new AppChatCancelRequest(), request))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
    }

    @Test
    void cancelChatToGenCode_成功_委托服务返回结果() {
        AppChatCancelRequest cancelRequest = new AppChatCancelRequest();
        cancelRequest.setAppId(5L);
        when(appChatService.cancelGeneration(5L, loginUser)).thenReturn(true);

        assertThat(controller.cancelChatToGenCode(cancelRequest, request).getData()).isTrue();
        verify(appChatService).cancelGeneration(5L, loginUser);
    }
}
