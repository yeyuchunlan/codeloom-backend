package com.yeyuchunlan.codeloombackend.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import com.mybatisflex.core.query.QueryWrapper;
import com.mybatisflex.spring.service.impl.ServiceImpl;
import com.yeyuchunlan.codeloombackend.generation.api.AiCodeGenTypeRoutingService;
import com.yeyuchunlan.codeloombackend.generation.factory.AiCodeGenTypeRoutingServiceFactory;
import com.yeyuchunlan.codeloombackend.generation.session.AppGenerationRegistry;
import com.yeyuchunlan.codeloombackend.generation.project.AppProjectContext;
import com.yeyuchunlan.codeloombackend.constant.AppConstant;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.exception.ThrowUtils;
import com.yeyuchunlan.codeloombackend.model.dto.app.AppAddRequest;
import com.yeyuchunlan.codeloombackend.model.dto.app.AppQueryRequest;
import com.yeyuchunlan.codeloombackend.model.entity.App;
import com.yeyuchunlan.codeloombackend.mapper.AppMapper;
import com.yeyuchunlan.codeloombackend.mapper.ChatEventLogMapper;
import com.yeyuchunlan.codeloombackend.mapper.ChatHistoryMapper;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.enums.BuildStatusEnum;
import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import com.yeyuchunlan.codeloombackend.model.vo.AppStatsVO;
import com.yeyuchunlan.codeloombackend.model.vo.AppVO;
import com.yeyuchunlan.codeloombackend.model.vo.BuildStatusVO;
import com.yeyuchunlan.codeloombackend.model.vo.UserVO;
import com.yeyuchunlan.codeloombackend.service.AppBuildService;
import com.yeyuchunlan.codeloombackend.service.AppChatService;
import com.yeyuchunlan.codeloombackend.service.AppService;
import com.yeyuchunlan.codeloombackend.service.ChatEventLogService;
import com.yeyuchunlan.codeloombackend.service.ChatHistoryService;
import com.yeyuchunlan.codeloombackend.service.ScreenshotService;
import com.yeyuchunlan.codeloombackend.service.UserService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 应用服务实现。
 *
 * @author yeyuchunlan
 */
@Slf4j
@Service
public class AppServiceImpl extends ServiceImpl<AppMapper, App>  implements AppService{

    @Resource
    private UserService userService;
    @Resource
    private AppChatService appChatService;
    @Resource
    private ChatHistoryService chatHistoryService;
    @Resource
    private ChatEventLogService chatEventLogService;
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

    @Resource
    private ChatHistoryMapper chatHistoryMapper;

    @Resource
    private ChatEventLogMapper chatEventLogMapper;

    @Value("${codeloom.deploy.host}")
    private String deployHost;

    @Override
    public Long createApp(AppAddRequest appAddRequest, User loginUser) {
        String initPrompt = appAddRequest.getInitPrompt();
        ThrowUtils.throwIf(StrUtil.isBlank(initPrompt), ErrorCode.PARAMS_ERROR, "初始化 prompt 不能为空");
        App app = new App();
        BeanUtil.copyProperties(appAddRequest, app);
        app.setUserId(loginUser.getId());
        app.setAppName(initPrompt.substring(0, Math.min(initPrompt.length(), 12)));
        AiCodeGenTypeRoutingService routingService = aiCodeGenTypeRoutingServiceFactory.createAiCodeGenTypeRoutingService();
        CodeGenTypeEnum selectedCodeGenType = routingService.routeCodeGenType(initPrompt);
        app.setCodeGenType(selectedCodeGenType.getValue());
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
        if (appQueryRequest == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "请求参数为空");
        }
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
        LocalDateTime startTime = appQueryRequest.getStartTime();
        LocalDateTime endTime = appQueryRequest.getEndTime();
        QueryWrapper queryWrapper = QueryWrapper.create()
                .eq("id", id)
                .like("appName", appName)
                .like("cover", cover)
                .like("initPrompt", initPrompt)
                .eq("codeGenType", codeGenType)
                .eq("deployKey", deployKey)
                .eq("priority", priority)
                .eq("userId", userId);
        if (startTime != null) {
            queryWrapper.ge("createTime", startTime);
        }
        if (endTime != null) {
            queryWrapper.le("createTime", endTime);
        }
        return queryWrapper.orderBy(sortField, "ascend".equals(sortOrder));
    }

    @Override
    public List<AppVO> getAppVOList(List<App> appList) {
        if (CollUtil.isEmpty(appList)) {
            return new ArrayList<>();
        }
        // 一次性批量查询用户信息，避免逐条查询的 N+1 问题
        Set<Long> userIds = appList.stream()
                .map(App::getUserId)
                .collect(Collectors.toSet());
        Map<Long, UserVO> userVOMap = userService.listByIds(userIds).stream()
                .collect(Collectors.toMap(User::getId, userService::getUserVO));
        return appList.stream().map(app -> {
            AppVO appVO = new AppVO();
            BeanUtil.copyProperties(app, appVO);
            appVO.setUser(userVOMap.get(app.getUserId()));
            return appVO;
        }).collect(Collectors.toList());
    }

    @Override
    public void fillAdminAppStats(List<AppVO> appVOList) {
        if (CollUtil.isEmpty(appVOList)) {
            return;
        }
        Set<Long> appIds = appVOList.stream()
                .map(AppVO::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (appIds.isEmpty()) {
            return;
        }
        Map<Long, AppStatsVO> turnStatsMap = new HashMap<>();
        List<AppStatsVO> turnStats = chatHistoryMapper.selectAppTurnStats(appIds);
        if (turnStats != null) {
            turnStats.forEach(item -> turnStatsMap.put(item.getAppId(), item));
        }
        Map<Long, AppStatsVO> errorStatsMap = new HashMap<>();
        List<AppStatsVO> errorStats = chatEventLogMapper.selectAppErrorCounts(appIds);
        if (errorStats != null) {
            errorStats.forEach(item -> errorStatsMap.put(item.getAppId(), item));
        }
        for (AppVO appVO : appVOList) {
            AppStatsVO turnStat = turnStatsMap.get(appVO.getId());
            AppStatsVO errorStat = errorStatsMap.get(appVO.getId());
            appVO.setTurnCount(turnStat == null || turnStat.getTurnCount() == null ? 0L : turnStat.getTurnCount());
            appVO.setLastGenTime(turnStat == null ? null : turnStat.getLastGenTime());
            appVO.setErrorCount(errorStat == null || errorStat.getErrorCount() == null ? 0L : errorStat.getErrorCount());
        }
    }

    @Override
    public void fillMyAppStats(List<AppVO> appVOList) {
        if (CollUtil.isEmpty(appVOList)) {
            return;
        }
        Set<Long> appIds = appVOList.stream()
                .map(AppVO::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (appIds.isEmpty()) {
            return;
        }
        Map<Long, AppStatsVO> turnStatsMap = new HashMap<>();
        List<AppStatsVO> turnStats = chatHistoryMapper.selectAppTurnStats(appIds);
        if (turnStats != null) {
            turnStats.forEach(item -> turnStatsMap.put(item.getAppId(), item));
        }
        Map<Long, AppStatsVO> statusMap = new HashMap<>();
        List<AppStatsVO> statusStats = chatEventLogMapper.selectLatestTurnStatus(appIds);
        if (statusStats != null) {
            statusStats.forEach(item -> statusMap.put(item.getAppId(), item));
        }
        for (AppVO appVO : appVOList) {
            AppStatsVO turnStat = turnStatsMap.get(appVO.getId());
            AppStatsVO statusStat = statusMap.get(appVO.getId());
            appVO.setTurnCount(turnStat == null || turnStat.getTurnCount() == null ? 0L : turnStat.getTurnCount());
            appVO.setLastGenTime(turnStat == null ? null : turnStat.getLastGenTime());
            appVO.setLastTurnStatus(statusStat == null ? null : statusStat.getStatus());
        }
    }

    @Override
    public String deployApp(Long appId, User loginUser) {
        ThrowUtils.throwIf(appId == null || appId <= 0, ErrorCode.PARAMS_ERROR, "应用 ID 不能为空");
        ThrowUtils.throwIf(loginUser == null, ErrorCode.NOT_LOGIN_ERROR, "用户未登录");
        App app = this.getById(appId);
        ThrowUtils.throwIf(app == null, ErrorCode.NOT_FOUND_ERROR, "应用不存在");
        if (!app.getUserId().equals(loginUser.getId())) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR, "无权限部署该应用");
        }
        String deployKey = app.getDeployKey();
        if (StrUtil.isBlank(deployKey)) {
            deployKey = RandomUtil.randomString(6);
        }
        CodeGenTypeEnum codeGenTypeEnum = CodeGenTypeEnum.getEnumByValue(app.getCodeGenType());
        ThrowUtils.throwIf(codeGenTypeEnum == null, ErrorCode.SYSTEM_ERROR, "不支持的代码生成类型");
        File sourceDir = AppProjectContext.of(appId, codeGenTypeEnum).projectRoot().toFile();
        if (!sourceDir.exists() || !sourceDir.isDirectory()) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "应用代码不存在，请先生成代码");
        }
        if (codeGenTypeEnum == CodeGenTypeEnum.VUE_PROJECT) {
            BuildStatusVO buildStatus = appBuildService.getStatus(appId);
            ThrowUtils.throwIf(BuildStatusEnum.BUILDING.getValue().equals(buildStatus.getStatus()),
                    ErrorCode.OPERATION_ERROR, "应用正在构建中，请稍后再试");
            ThrowUtils.throwIf(BuildStatusEnum.FAILED.getValue().equals(buildStatus.getStatus()),
                    ErrorCode.OPERATION_ERROR, "构建失败，请重新构建后再部署");
            ThrowUtils.throwIf(!BuildStatusEnum.SUCCESS.getValue().equals(buildStatus.getStatus()),
                    ErrorCode.OPERATION_ERROR, "应用尚未构建，请先生成或重新构建");
            File distDir = new File(sourceDir, "dist");
            ThrowUtils.throwIf(!new File(distDir, "index.html").exists(),
                    ErrorCode.SYSTEM_ERROR, "构建产物不存在，请重新构建");
            sourceDir = distDir;
        }
        // 先清空部署目录，避免上次部署的旧 assets 残留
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
        App updateApp = new App();
        updateApp.setId(appId);
        updateApp.setDeployKey(deployKey);
        updateApp.setDeployedTime(LocalDateTime.now());
        boolean updateResult = this.updateById(updateApp);
        ThrowUtils.throwIf(!updateResult, ErrorCode.OPERATION_ERROR, "更新应用部署信息失败");
        String appDeployUrl = String.format("%s/%s/", deployHost, deployKey);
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
        Thread.startVirtualThread(() -> {
            String screenshotUrl = screenshotService.generateAndUploadScreenshot(appUrl, appId);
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
        appChatService.releaseAppLock(appId);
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
