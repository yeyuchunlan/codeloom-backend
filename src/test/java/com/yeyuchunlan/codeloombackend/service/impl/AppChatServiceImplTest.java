package com.yeyuchunlan.codeloombackend.service.impl;

import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.generation.AiCodeGeneratorFacade;
import com.yeyuchunlan.codeloombackend.generation.session.AppGenerationRegistry;
import com.yeyuchunlan.codeloombackend.generation.stream.StreamHandlerExecutor;
import com.yeyuchunlan.codeloombackend.mapper.AppMapper;
import com.yeyuchunlan.codeloombackend.model.entity.App;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import com.yeyuchunlan.codeloombackend.service.AppBuildService;
import com.yeyuchunlan.codeloombackend.service.ChatHistoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AppChatServiceImplTest {

    private static final long APP_ID = 10L;
    private static final long USER_ID = 1L;

    private AppChatServiceImpl service;
    private AppMapper appMapper;
    private ChatHistoryService chatHistoryService;
    private AiCodeGeneratorFacade facade;
    private StreamHandlerExecutor streamHandlerExecutor;
    private AppBuildService appBuildService;
    private AppGenerationRegistry registry;
    private User loginUser;

    @BeforeEach
    void setUp() {
        service = new AppChatServiceImpl();
        appMapper = mock(AppMapper.class);
        chatHistoryService = mock(ChatHistoryService.class);
        facade = mock(AiCodeGeneratorFacade.class);
        streamHandlerExecutor = mock(StreamHandlerExecutor.class);
        appBuildService = mock(AppBuildService.class);
        registry = mock(AppGenerationRegistry.class);
        loginUser = User.builder().id(USER_ID).build();

        ReflectionTestUtils.setField(service, "appMapper", appMapper);
        ReflectionTestUtils.setField(service, "chatHistoryService", chatHistoryService);
        ReflectionTestUtils.setField(service, "aiCodeGeneratorFacade", facade);
        ReflectionTestUtils.setField(service, "streamHandlerExecutor", streamHandlerExecutor);
        ReflectionTestUtils.setField(service, "appBuildService", appBuildService);
        ReflectionTestUtils.setField(service, "appGenerationRegistry", registry);
        ReflectionTestUtils.setField(service, "maxConcurrentAiTurns", 2);
        ReflectionTestUtils.invokeMethod(service, "initAiTurnSemaphore");

        when(appMapper.selectOneById(APP_ID)).thenReturn(
                App.builder().id(APP_ID).userId(USER_ID).codeGenType("html").build());
        when(facade.generateAndSaveCodeStream(anyString(), any(), anyLong(), anyString()))
                .thenReturn(Flux.just("chunk"));
        when(streamHandlerExecutor.doExecute(any(), anyLong(), anyString(), any(), anyString(), anyString(), any()))
                .thenAnswer(invocation -> Flux.just("out"));
        when(registry.isCancelled(anyString())).thenReturn(false);
        when(registry.requestCancel(anyLong())).thenReturn(true);
    }

    private static void assertBizError(Runnable action, ErrorCode code, String messagePart) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining(messagePart)
                .extracting("code").isEqualTo(code.getCode());
    }

    @Test
    void chatToGenCode_应用ID非法_抛参数异常() {
        assertBizError(() -> service.chatToGenCode(null, "hi", loginUser),
                ErrorCode.PARAMS_ERROR, "应用 ID 不能为空");
        assertBizError(() -> service.chatToGenCode(0L, "hi", loginUser),
                ErrorCode.PARAMS_ERROR, "应用 ID 不能为空");
    }

    @Test
    void chatToGenCode_消息为空_抛参数异常() {
        assertBizError(() -> service.chatToGenCode(APP_ID, "  ", loginUser),
                ErrorCode.PARAMS_ERROR, "用户消息不能为空");
        assertBizError(() -> service.chatToGenCode(APP_ID, null, loginUser),
                ErrorCode.PARAMS_ERROR, "用户消息不能为空");
    }

    @Test
    void chatToGenCode_应用不存在_抛未找到() {
        when(appMapper.selectOneById(APP_ID)).thenReturn(null);

        assertBizError(() -> service.chatToGenCode(APP_ID, "hi", loginUser),
                ErrorCode.NOT_FOUND_ERROR, "应用不存在");
    }

    @Test
    void chatToGenCode_非本人_抛无权限() {
        when(appMapper.selectOneById(APP_ID)).thenReturn(
                App.builder().id(APP_ID).userId(999L).codeGenType("html").build());

        assertBizError(() -> service.chatToGenCode(APP_ID, "hi", loginUser),
                ErrorCode.NO_AUTH_ERROR, "无权限访问该应用");
    }

    @Test
    void chatToGenCode_不支持的类型_抛系统异常() {
        when(appMapper.selectOneById(APP_ID)).thenReturn(
                App.builder().id(APP_ID).userId(USER_ID).codeGenType("unknown").build());

        assertBizError(() -> service.chatToGenCode(APP_ID, "hi", loginUser),
                ErrorCode.SYSTEM_ERROR, "不支持的代码生成类型");
    }

    @Test
    void chatToGenCode_正常_写历史并返回流_完成后清理状态() {
        Flux<String> flux = service.chatToGenCode(APP_ID, "hi", loginUser);

        List<String> out = flux.collectList().block();

        assertThat(out).containsExactly("out");
        ArgumentCaptor<String> turnCaptor = ArgumentCaptor.forClass(String.class);
        verify(facade).generateAndSaveCodeStream(eq("hi"), eq(CodeGenTypeEnum.HTML), eq(APP_ID), turnCaptor.capture());
        String turnId = turnCaptor.getValue();
        verify(chatHistoryService).addUserMessage(APP_ID, "hi", USER_ID, turnId);
        verify(registry).begin(APP_ID, turnId);
        verify(streamHandlerExecutor).doExecute(any(), eq(APP_ID), eq("html"), eq(loginUser),
                eq(turnId), eq("hi"), any(AtomicBoolean.class));
        verify(registry).clear(APP_ID);

        assertThat(service.chatToGenCode(APP_ID, "again", loginUser).collectList().block()).containsExactly("out");
    }

    @Test
    void chatToGenCode_同一应用并发生成_第二次被拒绝() {
        Flux<String> first = service.chatToGenCode(APP_ID, "first", loginUser);

        assertBizError(() -> service.chatToGenCode(APP_ID, "second", loginUser),
                ErrorCode.OPERATION_ERROR, "该应用正在生成中");

        first.collectList().block();
        assertThat(service.chatToGenCode(APP_ID, "third", loginUser).collectList().block()).containsExactly("out");
    }

    @Test
    void chatToGenCode_全局并发超限_返回限流并释放应用锁() {
        ReflectionTestUtils.setField(service, "maxConcurrentAiTurns", 1);
        ReflectionTestUtils.invokeMethod(service, "initAiTurnSemaphore");
        when(appMapper.selectOneById(11L)).thenReturn(
                App.builder().id(11L).userId(USER_ID).codeGenType("html").build());

        Flux<String> app1 = service.chatToGenCode(APP_ID, "hi", loginUser);
        assertBizError(() -> service.chatToGenCode(11L, "hi", loginUser),
                ErrorCode.TOO_MANY_REQUEST, "当前生成任务较多");
        verify(chatHistoryService, never()).addUserMessage(eq(11L), anyString(), anyLong(), anyString());
        verify(facade, never()).generateAndSaveCodeStream(eq("hi"), any(), eq(11L), anyString());

        assertBizError(() -> service.chatToGenCode(11L, "hi", loginUser),
                ErrorCode.TOO_MANY_REQUEST, "当前生成任务较多");

        app1.collectList().block();
        assertThat(service.chatToGenCode(11L, "hi", loginUser).collectList().block()).containsExactly("out");
    }

    @Test
    void chatToGenCode_启动阶段异常_释放锁与名额并向上抛出() {
        doThrow(new RuntimeException("boom")).when(facade)
                .generateAndSaveCodeStream(anyString(), any(), anyLong(), anyString());

        assertThatThrownBy(() -> service.chatToGenCode(APP_ID, "hi", loginUser))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("boom");

        verify(registry).clear(APP_ID);
        doReturn(Flux.just("chunk")).when(facade)
                .generateAndSaveCodeStream(anyString(), any(), anyLong(), anyString());
        assertThat(service.chatToGenCode(APP_ID, "hi", loginUser).collectList().block()).containsExactly("out");
    }

    @Test
    void chatToGenCode_流错误时_释放锁与名额() {
        when(streamHandlerExecutor.doExecute(any(), anyLong(), anyString(), any(), anyString(), anyString(), any()))
                .thenReturn(Flux.error(new RuntimeException("stream error")));
        AtomicReference<Throwable> error = new AtomicReference<>();

        service.chatToGenCode(APP_ID, "hi", loginUser).subscribe(out -> { }, error::set);

        assertThat(error.get()).hasMessage("stream error");
        verify(registry).clear(APP_ID);
        doReturn(Flux.just("out")).when(streamHandlerExecutor)
                .doExecute(any(), anyLong(), anyString(), any(), anyString(), anyString(), any());
        assertThat(service.chatToGenCode(APP_ID, "hi", loginUser).collectList().block()).containsExactly("out");
    }

    @Test
    void chatToGenCode_Vue项目且代码变化且未取消_完成后触发构建() {
        when(appMapper.selectOneById(APP_ID)).thenReturn(
                App.builder().id(APP_ID).userId(USER_ID).codeGenType("vue_project").build());
        when(streamHandlerExecutor.doExecute(any(), anyLong(), anyString(), any(), anyString(), anyString(), any()))
                .thenAnswer(invocation -> {
                    AtomicBoolean changed = invocation.getArgument(6);
                    changed.set(true);
                    return Flux.just("out");
                });

        service.chatToGenCode(APP_ID, "hi", loginUser).collectList().block();

        verify(appBuildService).triggerBuild(APP_ID);
    }

    @Test
    void chatToGenCode_Vue项目代码未变化_不触发构建() {
        when(appMapper.selectOneById(APP_ID)).thenReturn(
                App.builder().id(APP_ID).userId(USER_ID).codeGenType("vue_project").build());
        when(streamHandlerExecutor.doExecute(any(), anyLong(), anyString(), any(), anyString(), anyString(), any()))
                .thenAnswer(invocation -> Flux.just("out"));

        service.chatToGenCode(APP_ID, "hi", loginUser).collectList().block();

        verify(appBuildService, never()).triggerBuild(anyLong());
    }

    @Test
    void chatToGenCode_Vue项目已取消_不触发构建() {
        when(appMapper.selectOneById(APP_ID)).thenReturn(
                App.builder().id(APP_ID).userId(USER_ID).codeGenType("vue_project").build());
        when(registry.isCancelled(anyString())).thenReturn(true);
        when(streamHandlerExecutor.doExecute(any(), anyLong(), anyString(), any(), anyString(), anyString(), any()))
                .thenAnswer(invocation -> {
                    AtomicBoolean changed = invocation.getArgument(6);
                    changed.set(true);
                    return Flux.just("out");
                });

        service.chatToGenCode(APP_ID, "hi", loginUser).collectList().block();

        verify(appBuildService, never()).triggerBuild(anyLong());
    }

    @Test
    void chatToGenCode_HTML项目代码变化_不触发构建() {
        when(streamHandlerExecutor.doExecute(any(), anyLong(), anyString(), any(), anyString(), anyString(), any()))
                .thenAnswer(invocation -> {
                    AtomicBoolean changed = invocation.getArgument(6);
                    changed.set(true);
                    return Flux.just("out");
                });

        service.chatToGenCode(APP_ID, "hi", loginUser).collectList().block();

        verify(appBuildService, never()).triggerBuild(anyLong());
    }

    @Test
    void chatToGenCode_触发构建异常_不影响流完成() {
        when(appMapper.selectOneById(APP_ID)).thenReturn(
                App.builder().id(APP_ID).userId(USER_ID).codeGenType("vue_project").build());
        when(streamHandlerExecutor.doExecute(any(), anyLong(), anyString(), any(), anyString(), anyString(), any()))
                .thenAnswer(invocation -> {
                    AtomicBoolean changed = invocation.getArgument(6);
                    changed.set(true);
                    return Flux.just("out");
                });
        doThrow(new RuntimeException("build trigger fail")).when(appBuildService).triggerBuild(APP_ID);

        List<String> out = service.chatToGenCode(APP_ID, "hi", loginUser).collectList().block();

        assertThat(out).containsExactly("out");
        verify(appBuildService).triggerBuild(APP_ID);
    }

    @Test
    void cancelGeneration_参数非法_抛参数异常() {
        assertBizError(() -> service.cancelGeneration(null, loginUser),
                ErrorCode.PARAMS_ERROR, "应用 ID 不能为空");
        assertBizError(() -> service.cancelGeneration(0L, loginUser),
                ErrorCode.PARAMS_ERROR, "应用 ID 不能为空");
    }

    @Test
    void cancelGeneration_应用不存在_抛未找到() {
        when(appMapper.selectOneById(APP_ID)).thenReturn(null);

        assertBizError(() -> service.cancelGeneration(APP_ID, loginUser),
                ErrorCode.NOT_FOUND_ERROR, "应用不存在");
    }

    @Test
    void cancelGeneration_非本人_抛无权限() {
        when(appMapper.selectOneById(APP_ID)).thenReturn(
                App.builder().id(APP_ID).userId(999L).codeGenType("html").build());

        assertBizError(() -> service.cancelGeneration(APP_ID, loginUser),
                ErrorCode.NO_AUTH_ERROR, "无权限操作该应用");
    }

    @Test
    void cancelGeneration_成功_委托注册表取消() {
        assertThat(service.cancelGeneration(APP_ID, loginUser)).isTrue();
        verify(registry).requestCancel(APP_ID);

        when(registry.requestCancel(APP_ID)).thenReturn(false);
        assertThat(service.cancelGeneration(APP_ID, loginUser)).isFalse();
    }

    @Test
    void releaseAppLock_移除旧锁_可在旧流未结束时重新发起生成() {
        Flux<String> old = service.chatToGenCode(APP_ID, "first", loginUser);
        assertBizError(() -> service.chatToGenCode(APP_ID, "second", loginUser),
                ErrorCode.OPERATION_ERROR, "该应用正在生成中");

        service.releaseAppLock(APP_ID);

        assertThat(service.chatToGenCode(APP_ID, "third", loginUser).collectList().block()).containsExactly("out");
    }
}
