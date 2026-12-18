package com.yeyuchunlan.codeloombackend.service.impl;

import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.exception.ThrowUtils;
import com.yeyuchunlan.codeloombackend.generation.AiCodeGeneratorFacade;
import com.yeyuchunlan.codeloombackend.generation.session.AppGenerationRegistry;
import com.yeyuchunlan.codeloombackend.generation.stream.StreamHandlerExecutor;
import com.yeyuchunlan.codeloombackend.mapper.AppMapper;
import com.yeyuchunlan.codeloombackend.model.entity.App;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.enums.ChatHistoryMessageTypeEnum;
import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import com.yeyuchunlan.codeloombackend.service.AppBuildService;
import com.yeyuchunlan.codeloombackend.service.AppChatService;
import com.yeyuchunlan.codeloombackend.service.ChatHistoryService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 应用聊天生成服务实现。
 */
@Slf4j
@Service
public class AppChatServiceImpl implements AppChatService {

    @Resource
    private AppMapper appMapper;
    @Resource
    private ChatHistoryService chatHistoryService;
    @Resource
    private AiCodeGeneratorFacade aiCodeGeneratorFacade;
    @Resource
    private StreamHandlerExecutor streamHandlerExecutor;
    @Resource
    private AppBuildService appBuildService;
    @Resource
    private AppGenerationRegistry appGenerationRegistry;

    @Value("${codeloom.ai.max-concurrent:8}")
    private int maxConcurrentAiTurns;

    /**
     * 按应用的生成锁：同一应用同一时刻只允许一个生成流程。
     */
    private final ConcurrentHashMap<Long, Semaphore> appLocks = new ConcurrentHashMap<>();

    /**
     * 全局 AI 生成并发上限：跨应用、跨用户兜底，超限直接拒绝而不是排队占线程。
     */
    private Semaphore aiTurnSemaphore;

    @PostConstruct
    private void initAiTurnSemaphore() {
        aiTurnSemaphore = new Semaphore(Math.max(1, maxConcurrentAiTurns));
    }

    @Override
    public Flux<String> chatToGenCode(Long appId, String message, User loginUser) {
        // 1. 参数校验
        ThrowUtils.throwIf(appId == null || appId <= 0, ErrorCode.PARAMS_ERROR, "应用 ID 不能为空");
        ThrowUtils.throwIf(StrUtil.isBlank(message), ErrorCode.PARAMS_ERROR, "用户消息不能为空");
        // 2. 查询应用信息
        App app = appMapper.selectOneById(appId);
        ThrowUtils.throwIf(app == null, ErrorCode.NOT_FOUND_ERROR, "应用不存在");
        // 3. 验证用户是否有权限访问该应用，仅本人可以生成代码
        if (!app.getUserId().equals(loginUser.getId())) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR, "无权限访问该应用");
        }
        // 4. 获取应用的代码生成类型
        String codeGenTypeStr = app.getCodeGenType();
        CodeGenTypeEnum codeGenTypeEnum = CodeGenTypeEnum.getEnumByValue(codeGenTypeStr);
        if (codeGenTypeEnum == null) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "不支持的代码生成类型");
        }
        // 5. 按应用加并发锁（同一应用同一时刻只允许一个生成）
        Semaphore lock = appLocks.computeIfAbsent(appId, key -> new Semaphore(1));
        if (!lock.tryAcquire()) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "该应用正在生成中，请稍后再试");
        }
        // 全局并发兜底：校验都通过后再占名额，避免被拒绝的请求写历史或占应用锁
        if (!aiTurnSemaphore.tryAcquire()) {
            lock.release();
            throw new BusinessException(ErrorCode.TOO_MANY_REQUEST, "当前生成任务较多，请稍后再试");
        }
        try {
            // 6. 通过校验后，添加用户消息到对话历史
            chatHistoryService.addChatMessage(appId, message, ChatHistoryMessageTypeEnum.USER.getValue(), loginUser.getId());
            // 7. 生成轮次标识并调用 AI 生成代码（流式）
            String turnId = IdUtil.fastSimpleUUID();
            appGenerationRegistry.begin(appId, turnId);
            Flux<String> codeStream = aiCodeGeneratorFacade.generateAndSaveCodeStream(message, codeGenTypeEnum, appId, turnId);
            // 记录本次回复是否真的执行过写文件/改文件/删文件
            AtomicBoolean codeChanged = new AtomicBoolean(false);
            // 8. 收集 AI 响应内容并在完成后记录到对话历史
            return streamHandlerExecutor.doExecute(codeStream, appId, codeGenTypeEnum.getValue(), loginUser,
                            turnId, message, codeChanged)
                    .doOnComplete(() -> {
                        // Vue 项目只在代码确实变化且未被停止时自动构建，避免纯文字回复也跑 npm
                        if (codeGenTypeEnum == CodeGenTypeEnum.VUE_PROJECT
                                && codeChanged.get()
                                && !appGenerationRegistry.isCancelled(turnId)) {
                            try {
                                appBuildService.triggerBuild(appId);
                            } catch (Exception e) {
                                log.error("触发 Vue 自动构建失败, appId={}", appId, e);
                            }
                        }
                    })
                    .doFinally(signal -> {
                        appGenerationRegistry.clear(appId);
                        lock.release();
                        aiTurnSemaphore.release();
                    });
        } catch (RuntimeException e) {
            appGenerationRegistry.clear(appId);
            lock.release();
            aiTurnSemaphore.release();
            throw e;
        }
    }

    @Override
    public boolean cancelGeneration(Long appId, User loginUser) {
        ThrowUtils.throwIf(appId == null || appId <= 0, ErrorCode.PARAMS_ERROR, "应用 ID 不能为空");
        App app = appMapper.selectOneById(appId);
        ThrowUtils.throwIf(app == null, ErrorCode.NOT_FOUND_ERROR, "应用不存在");
        if (!app.getUserId().equals(loginUser.getId())) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR, "无权限操作该应用");
        }
        return appGenerationRegistry.requestCancel(appId);
    }

    @Override
    public void releaseAppLock(Long appId) {
        appLocks.remove(appId);
    }
}
