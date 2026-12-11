package com.yeyuchunlan.codeloombackend.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import com.mybatisflex.core.query.QueryWrapper;
import com.mybatisflex.spring.service.impl.ServiceImpl;
import com.yeyuchunlan.codeloombackend.ai.AiCodeGenTypeRoutingService;
import com.yeyuchunlan.codeloombackend.ai.AiCodeGenTypeRoutingServiceFactory;
import com.yeyuchunlan.codeloombackend.ai.AppGenerationRegistry;
import com.yeyuchunlan.codeloombackend.ai.tools.AppProjectContext;
import com.yeyuchunlan.codeloombackend.constant.AppConstant;
import com.yeyuchunlan.codeloombackend.core.AiCodeGeneratorFacade;
import com.yeyuchunlan.codeloombackend.core.handler.StreamHandlerExecutor;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.exception.ThrowUtils;
import com.yeyuchunlan.codeloombackend.model.dto.app.AppAddRequest;
import com.yeyuchunlan.codeloombackend.model.dto.app.AppQueryRequest;
import com.yeyuchunlan.codeloombackend.model.entity.App;
import com.yeyuchunlan.codeloombackend.mapper.AppMapper;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.enums.BuildStatusEnum;
import com.yeyuchunlan.codeloombackend.model.enums.ChatHistoryMessageTypeEnum;
import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import com.yeyuchunlan.codeloombackend.model.vo.AppVO;
import com.yeyuchunlan.codeloombackend.model.vo.BuildStatusVO;
import com.yeyuchunlan.codeloombackend.model.vo.UserVO;
import com.yeyuchunlan.codeloombackend.service.AppBuildService;
import com.yeyuchunlan.codeloombackend.service.AppService;
import com.yeyuchunlan.codeloombackend.service.ChatEventLogService;
import com.yeyuchunlan.codeloombackend.service.ChatHistoryService;
import com.yeyuchunlan.codeloombackend.service.ScreenshotService;
import com.yeyuchunlan.codeloombackend.service.UserService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.io.File;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * 应用 服务层实现。
 *
 * @author yeyuchunlan
 */
@Slf4j
@Service
public class AppServiceImpl extends ServiceImpl<AppMapper, App>  implements AppService{


    @Resource
    private UserService userService;
    @Resource
    private AiCodeGeneratorFacade aiCodeGeneratorFacade;
    @Resource
    private ChatHistoryService chatHistoryService;
    @Resource
    private ChatEventLogService chatEventLogService;
    @Resource
    private StreamHandlerExecutor streamHandlerExecutor;
    @Resource
    private AppBuildService appBuildService;
    @Resource
    private ScreenshotService screenshotService;
    @Resource
    private AiCodeGenTypeRoutingServiceFactory aiCodeGenTypeRoutingServiceFactory;

    @Resource
    private AppGenerationRegistry appGenerationRegistry;

    @Resource
    private CacheManager cacheManager;

    @Value("${codeloom.deploy.host}")
    private String deployHost;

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
    public Long createApp(AppAddRequest appAddRequest, User loginUser) {
        // 参数校验
        String initPrompt = appAddRequest.getInitPrompt();
        ThrowUtils.throwIf(StrUtil.isBlank(initPrompt), ErrorCode.PARAMS_ERROR, "初始化 prompt 不能为空");
        // 构造入库对象
        App app = new App();
        BeanUtil.copyProperties(appAddRequest, app);
        app.setUserId(loginUser.getId());
        // 应用名称暂时为 initPrompt 前 12 位
        app.setAppName(initPrompt.substring(0, Math.min(initPrompt.length(), 12)));
        //使用 AI 智能选择代码生成类型（多例模式）
        AiCodeGenTypeRoutingService routingService = aiCodeGenTypeRoutingServiceFactory.createAiCodeGenTypeRoutingService();
        CodeGenTypeEnum selectedCodeGenType = routingService.routeCodeGenType(initPrompt);
        app.setCodeGenType(selectedCodeGenType.getValue());
        // 插入数据库
        boolean result = this.save(app);
        ThrowUtils.throwIf(!result, ErrorCode.OPERATION_ERROR);
        log.info("应用创建成功，ID: {}, 类型: {}", app.getId(), selectedCodeGenType.getValue());
        return app.getId();
    }

    @Override
    public AppVO getAppVO(App app) {
        if (app == null) {
            return null;
        }
        AppVO appVO = new AppVO();
        BeanUtil.copyProperties(app, appVO);
        // 关联查询用户信息
        Long userId = app.getUserId();
        if (userId != null) {
            User user = userService.getById(userId);
            UserVO userVO = userService.getUserVO(user);
            appVO.setUser(userVO);
        }
        return appVO;
    }

    @Override
    public QueryWrapper getQueryWrapper(AppQueryRequest appQueryRequest) {
        // 校验请求参数
        if (appQueryRequest == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "请求参数为空");
        }
        //获取请求参数
        Long id = appQueryRequest.getId();
        String appName = appQueryRequest.getAppName();
        String cover = appQueryRequest.getCover();
        String initPrompt = appQueryRequest.getInitPrompt();
        String codeGenType = appQueryRequest.getCodeGenType();
        String deployKey = appQueryRequest.getDeployKey();
        Integer priority = appQueryRequest.getPriority();
        Long userId = appQueryRequest.getUserId();
        String sortField = appQueryRequest.getSortField();
        String sortOrder = appQueryRequest.getSortOrder();
        //构造查询条件
        return QueryWrapper.create()
                .eq("id", id)
                .like("appName", appName)
                .like("cover", cover)
                .like("initPrompt", initPrompt)
                .eq("codeGenType", codeGenType)
                .eq("deployKey", deployKey)
                .eq("priority", priority)
                .eq("userId", userId)
                .orderBy(sortField, "ascend".equals(sortOrder));
    }

    @Override
    public List<AppVO> getAppVOList(List<App> appList) {
        // 1. 空列表直接返回空集合，避免无意义的后续处理
        if (CollUtil.isEmpty(appList)) {
            return new ArrayList<>();
        }
        // 2. 收集所有用户 id，用于一次性批量查询用户信息，避免逐条查询的 N+1 问题
        Set<Long> userIds = appList.stream()
                .map(App::getUserId)
                .collect(Collectors.toSet());
        // 3. 将用户列表转换为 id -> UserVO 的映射，便于按用户 id 直接取值
        Map<Long, UserVO> userVOMap = userService.listByIds(userIds).stream()
                .collect(Collectors.toMap(User::getId, userService::getUserVO));
        // 4. 逐个转换为 VO，直接用批量查询到的用户信息填充，不再逐条查询
        return appList.stream().map(app -> {
            AppVO appVO = new AppVO();
            BeanUtil.copyProperties(app, appVO);
            appVO.setUser(userVOMap.get(app.getUserId()));
            return appVO;
        }).collect(Collectors.toList());
    }

    @Override
    public Flux<String> chatToGenCode(Long appId, String message, User loginUser) {
        // 1. 参数校验
        ThrowUtils.throwIf(appId == null || appId <= 0, ErrorCode.PARAMS_ERROR, "应用 ID 不能为空");
        ThrowUtils.throwIf(StrUtil.isBlank(message), ErrorCode.PARAMS_ERROR, "用户消息不能为空");
        // 2. 查询应用信息
        App app = this.getById(appId);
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
        App app = this.getById(appId);
        ThrowUtils.throwIf(app == null, ErrorCode.NOT_FOUND_ERROR, "应用不存在");
        if (!app.getUserId().equals(loginUser.getId())) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR, "无权限操作该应用");
        }
        return appGenerationRegistry.requestCancel(appId);
    }


    @Override
    public String deployApp(Long appId, User loginUser) {
        // 1. 参数校验
        ThrowUtils.throwIf(appId == null || appId <= 0, ErrorCode.PARAMS_ERROR, "应用 ID 不能为空");
        ThrowUtils.throwIf(loginUser == null, ErrorCode.NOT_LOGIN_ERROR, "用户未登录");
        // 2. 查询应用信息
        App app = this.getById(appId);
        ThrowUtils.throwIf(app == null, ErrorCode.NOT_FOUND_ERROR, "应用不存在");
        // 3. 验证用户是否有权限部署该应用，仅本人可以部署
        if (!app.getUserId().equals(loginUser.getId())) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR, "无权限部署该应用");
        }
        // 4. 检查是否已有 deployKey
        String deployKey = app.getDeployKey();
        // 没有则生成 6 位 deployKey（大小写字母 + 数字）
        if (StrUtil.isBlank(deployKey)) {
            deployKey = RandomUtil.randomString(6);
        }
        // 5. 获取代码生成类型，构建源目录路径
        CodeGenTypeEnum codeGenTypeEnum = CodeGenTypeEnum.getEnumByValue(app.getCodeGenType());
        ThrowUtils.throwIf(codeGenTypeEnum == null, ErrorCode.SYSTEM_ERROR, "不支持的代码生成类型");
        File sourceDir = AppProjectContext.of(appId, codeGenTypeEnum).projectRoot().toFile();
        // 6. 检查源目录是否存在
        if (!sourceDir.exists() || !sourceDir.isDirectory()) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "应用代码不存在，请先生成代码");
        }
        // 7. Vue 项目直接使用自动构建好的 dist，不再同步打包
        if (codeGenTypeEnum == CodeGenTypeEnum.VUE_PROJECT) {
            BuildStatusVO buildStatus = appBuildService.getStatus(appId);
            ThrowUtils.throwIf(BuildStatusEnum.BUILDING.getValue().equals(buildStatus.getStatus()),
                    ErrorCode.OPERATION_ERROR, "应用正在构建中，请稍后再试");
            ThrowUtils.throwIf(BuildStatusEnum.FAILED.getValue().equals(buildStatus.getStatus()),
                    ErrorCode.OPERATION_ERROR, "构建失败，请重新构建后再部署");
            ThrowUtils.throwIf(!BuildStatusEnum.SUCCESS.getValue().equals(buildStatus.getStatus()),
                    ErrorCode.OPERATION_ERROR, "应用尚未构建，请先生成或重新构建");
            // 检查 dist 目录是否存在
            File distDir = new File(sourceDir, "dist");
            ThrowUtils.throwIf(!new File(distDir, "index.html").exists(),
                    ErrorCode.SYSTEM_ERROR, "构建产物不存在，请重新构建");
            // 将 dist 目录作为部署源
            sourceDir = distDir;
        }
        // 8. 复制文件到部署目录（先清空，避免上次部署的旧 assets 残留）
        String deployDirPath = AppConstant.CODE_DEPLOY_ROOT_DIR + File.separator + deployKey;
        try {
            File deployDir = new File(deployDirPath);
            if (deployDir.exists()) {
                FileUtil.clean(deployDir);
            }
            FileUtil.copyContent(sourceDir, deployDir, true);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "部署失败：" + e.getMessage());
        }
        // 9. 更新应用的 deployKey 和部署时间
        App updateApp = new App();
        updateApp.setId(appId);
        updateApp.setDeployKey(deployKey);
        updateApp.setDeployedTime(LocalDateTime.now());
        boolean updateResult = this.updateById(updateApp);
        ThrowUtils.throwIf(!updateResult, ErrorCode.OPERATION_ERROR, "更新应用部署信息失败");
        // 10. 构建应用访问 URL
        String appDeployUrl = String.format("%s/%s/", deployHost, deployKey);
        // 11. 异步生成截图并更新应用封面
        generateAppScreenshotAsync(appId, appDeployUrl);
        return appDeployUrl;

    }


    /**
     * 异步生成应用截图并更新封面
     *
     * @param appId  应用ID
     * @param appUrl 应用访问URL
     */
    @Override
    public void generateAppScreenshotAsync(Long appId, String appUrl) {
        // 使用虚拟线程异步执行
        Thread.startVirtualThread(() -> {
            // 调用截图服务生成截图并上传
            String screenshotUrl = screenshotService.generateAndUploadScreenshot(appUrl, appId);
            // 更新应用封面字段
            App updateApp = new App();
            updateApp.setId(appId);
            updateApp.setCover(screenshotUrl);
            boolean updated = this.updateById(updateApp);
            ThrowUtils.throwIf(!updated, ErrorCode.OPERATION_ERROR, "更新应用封面字段失败");
            // 封面是精选列表字段，更新后清掉缓存避免最长 5 分钟的旧封面
            Cache goodAppCache = cacheManager.getCache(AppConstant.GOOD_APP_CACHE_NAME);
            if (goodAppCache != null) {
                goodAppCache.clear();
            }
        });
    }


    /**
     * 删除应用：先逻辑删应用，再清理运行态并软删关联数据。
     *
     * @param id 应用ID
     * @return 是否成功
     */
    @Override
    @CacheEvict(value = AppConstant.GOOD_APP_CACHE_NAME, allEntries = true)
    public boolean removeById(Serializable id) {
        if (id == null) {
            return false;
        }
        // 转换为 Long 类型
        Long appId = Long.valueOf(id.toString());
        if (appId <= 0) {
            return false;
        }
        boolean removed = super.removeById(id);
        if (!removed) {
            return false;
        }
        // 应用已不可见，后续清理失败只记日志，由定时任务兜底
        try {
            appGenerationRegistry.requestCancel(appId);
        } catch (Exception e) {
            log.error("取消应用生成失败, appId={}", appId, e);
        }
        try {
            appBuildService.removeStatus(appId);
        } catch (Exception e) {
            log.error("清理应用构建状态失败, appId={}", appId, e);
        }
        try {
            appGenerationRegistry.remove(appId);
        } catch (Exception e) {
            log.error("清理应用生成注册表失败, appId={}", appId, e);
        }
        appLocks.remove(appId);
        try {
            chatHistoryService.deleteByAppId(appId);
        } catch (Exception e) {
            log.error("删除应用关联对话历史失败, appId={}", appId, e);
        }
        try {
            chatEventLogService.deleteByAppId(appId);
        } catch (Exception e) {
            log.error("删除应用关联事件日志失败, appId={}", appId, e);
        }
        return true;
    }

}
