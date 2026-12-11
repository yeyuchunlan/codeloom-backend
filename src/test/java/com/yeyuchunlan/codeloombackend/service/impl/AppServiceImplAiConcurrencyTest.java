package com.yeyuchunlan.codeloombackend.service.impl;

import com.yeyuchunlan.codeloombackend.ai.AppGenerationRegistry;
import com.yeyuchunlan.codeloombackend.core.AiCodeGeneratorFacade;
import com.yeyuchunlan.codeloombackend.core.handler.StreamHandlerExecutor;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.model.entity.App;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import com.yeyuchunlan.codeloombackend.service.AppBuildService;
import com.yeyuchunlan.codeloombackend.service.ChatHistoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;

import java.io.Serializable;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Semaphore;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 全局 AI 并发上限：准入、拒绝不写历史、各终止路径释放名额。
 */
class AppServiceImplAiConcurrencyTest {

    private static final long USER_ID = 9L;

    private TestableAppServiceImpl service;
    private AiCodeGeneratorFacade aiCodeGeneratorFacade;
    private ChatHistoryService chatHistoryService;
    private StreamHandlerExecutor streamHandlerExecutor;
    private User user;

    @BeforeEach
    void setUp() {
        aiCodeGeneratorFacade = mock(AiCodeGeneratorFacade.class);
        chatHistoryService = mock(ChatHistoryService.class);
        streamHandlerExecutor = mock(StreamHandlerExecutor.class);
        when(streamHandlerExecutor.doExecute(any(), anyLong(), anyString(), any(), anyString(), anyString(), any()))
                .thenAnswer(invocation -> invocation.getArgument(0));

        service = new TestableAppServiceImpl();
        service.putApp(app(1L));
        service.putApp(app(2L));
        ReflectionTestUtils.setField(service, "aiCodeGeneratorFacade", aiCodeGeneratorFacade);
        ReflectionTestUtils.setField(service, "chatHistoryService", chatHistoryService);
        ReflectionTestUtils.setField(service, "streamHandlerExecutor", streamHandlerExecutor);
        ReflectionTestUtils.setField(service, "appBuildService", mock(AppBuildService.class));
        ReflectionTestUtils.setField(service, "appGenerationRegistry", mock(AppGenerationRegistry.class));
        ReflectionTestUtils.setField(service, "maxConcurrentAiTurns", 1);
        ReflectionTestUtils.invokeMethod(service, "initAiTurnSemaphore");

        user = new User();
        user.setId(USER_ID);
    }

    @Test
    void rejectsWhenLimitReachedAndDoesNotWriteHistory() {
        when(aiCodeGeneratorFacade.generateAndSaveCodeStream(anyString(), any(), any(), anyString()))
                .thenReturn(Flux.never());
        service.chatToGenCode(1L, "hi", user);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.chatToGenCode(2L, "hi", user));
        assertEquals(ErrorCode.TOO_MANY_REQUEST.getCode(), error.getCode());
        assertEquals(0, availablePermits());
        verify(chatHistoryService, times(1)).addChatMessage(anyLong(), anyString(), anyString(), anyLong());

        // 再次被拒仍是并发上限错误，而不是“该应用正在生成中”，说明拒绝路径已释放应用锁
        BusinessException again = assertThrows(BusinessException.class,
                () -> service.chatToGenCode(2L, "hi", user));
        assertEquals(ErrorCode.TOO_MANY_REQUEST.getCode(), again.getCode());
    }

    @Test
    void releasesPermitAfterStreamCompletes() {
        when(aiCodeGeneratorFacade.generateAndSaveCodeStream(anyString(), any(), any(), anyString()))
                .thenReturn(Flux.just("chunk"));

        service.chatToGenCode(1L, "hi", user).blockLast();
        assertEquals(1, availablePermits());

        assertDoesNotThrow(() -> service.chatToGenCode(2L, "hi", user));
        assertEquals(0, availablePermits());
    }

    @Test
    void releasesPermitAfterStreamError() {
        when(aiCodeGeneratorFacade.generateAndSaveCodeStream(anyString(), any(), any(), anyString()))
                .thenReturn(Flux.error(new RuntimeException("boom")));

        service.chatToGenCode(1L, "hi", user).subscribe(chunk -> { }, error -> { });
        assertEquals(1, availablePermits());

        assertDoesNotThrow(() -> service.chatToGenCode(2L, "hi", user));
    }

    @Test
    void releasesPermitAfterStreamCancelled() {
        when(aiCodeGeneratorFacade.generateAndSaveCodeStream(anyString(), any(), any(), anyString()))
                .thenReturn(Flux.never());

        Disposable disposable = service.chatToGenCode(1L, "hi", user).subscribe();
        assertEquals(0, availablePermits());

        disposable.dispose();
        assertEquals(1, availablePermits());
    }

    private int availablePermits() {
        Semaphore semaphore = (Semaphore) ReflectionTestUtils.getField(service, "aiTurnSemaphore");
        return semaphore.availablePermits();
    }

    private App app(long id) {
        App app = new App();
        app.setId(id);
        app.setUserId(USER_ID);
        app.setCodeGenType(CodeGenTypeEnum.HTML.getValue());
        return app;
    }

    /**
     * 跳过数据库查询，其余逻辑走真实实现。
     */
    private static class TestableAppServiceImpl extends AppServiceImpl {

        private final Map<Long, App> apps = new HashMap<>();

        void putApp(App app) {
            apps.put(app.getId(), app);
        }

        @Override
        public App getById(Serializable id) {
            return apps.get(((Long) id).longValue());
        }
    }
}
