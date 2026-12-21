package com.yeyuchunlan.codeloombackend.service.impl;

import cn.hutool.core.io.FileUtil;
import com.yeyuchunlan.codeloombackend.constant.AppConstant;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.generation.api.AiCodeGenTypeRoutingService;
import com.yeyuchunlan.codeloombackend.generation.factory.AiCodeGenTypeRoutingServiceFactory;
import com.yeyuchunlan.codeloombackend.generation.project.AppProjectContext;
import com.yeyuchunlan.codeloombackend.generation.session.AppGenerationRegistry;
import com.yeyuchunlan.codeloombackend.mapper.AppMapper;
import com.yeyuchunlan.codeloombackend.mapper.ChatEventLogMapper;
import com.yeyuchunlan.codeloombackend.mapper.ChatHistoryMapper;
import com.yeyuchunlan.codeloombackend.model.dto.app.AppAddRequest;
import com.yeyuchunlan.codeloombackend.model.dto.app.AppQueryRequest;
import com.yeyuchunlan.codeloombackend.model.entity.App;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.enums.BuildStatusEnum;
import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import com.yeyuchunlan.codeloombackend.model.vo.AppStatsVO;
import com.yeyuchunlan.codeloombackend.model.vo.AppVO;
import com.yeyuchunlan.codeloombackend.model.vo.BuildStatusVO;
import com.yeyuchunlan.codeloombackend.model.vo.UserVO;
import com.yeyuchunlan.codeloombackend.service.AppBuildService;
import com.yeyuchunlan.codeloombackend.service.AppChatService;
import com.yeyuchunlan.codeloombackend.service.ChatEventLogService;
import com.yeyuchunlan.codeloombackend.service.ChatHistoryService;
import com.yeyuchunlan.codeloombackend.service.ScreenshotService;
import com.yeyuchunlan.codeloombackend.service.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AppServiceImplTest {

    private static final long APP_ID = 820001L;
    private static final long USER_ID = 1L;

    private AppServiceImpl service;
    private UserService userService;
    private AppChatService appChatService;
    private ChatHistoryService chatHistoryService;
    private ChatEventLogService chatEventLogService;
    private AppBuildService appBuildService;
    private ScreenshotService screenshotService;
    private AiCodeGenTypeRoutingServiceFactory routingFactory;
    private AiCodeGenTypeRoutingService routingService;
    private AppGenerationRegistry registry;
    private CacheManager cacheManager;
    private AppMapper mapper;
    private ChatHistoryMapper chatHistoryMapper;
    private ChatEventLogMapper chatEventLogMapper;

    @BeforeEach
    void setUp() {
        service = new AppServiceImpl();
        userService = mock(UserService.class);
        appChatService = mock(AppChatService.class);
        chatHistoryService = mock(ChatHistoryService.class);
        chatEventLogService = mock(ChatEventLogService.class);
        appBuildService = mock(AppBuildService.class);
        screenshotService = mock(ScreenshotService.class);
        routingFactory = mock(AiCodeGenTypeRoutingServiceFactory.class);
        routingService = mock(AiCodeGenTypeRoutingService.class);
        registry = mock(AppGenerationRegistry.class);
        cacheManager = mock(CacheManager.class);
        mapper = mock(AppMapper.class);
        chatHistoryMapper = mock(ChatHistoryMapper.class);
        chatEventLogMapper = mock(ChatEventLogMapper.class);
        when(routingFactory.createAiCodeGenTypeRoutingService()).thenReturn(routingService);

        ReflectionTestUtils.setField(service, "userService", userService);
        ReflectionTestUtils.setField(service, "appChatService", appChatService);
        ReflectionTestUtils.setField(service, "chatHistoryService", chatHistoryService);
        ReflectionTestUtils.setField(service, "chatEventLogService", chatEventLogService);
        ReflectionTestUtils.setField(service, "appBuildService", appBuildService);
        ReflectionTestUtils.setField(service, "screenshotService", screenshotService);
        ReflectionTestUtils.setField(service, "aiCodeGenTypeRoutingServiceFactory", routingFactory);
        ReflectionTestUtils.setField(service, "appGenerationRegistry", registry);
        ReflectionTestUtils.setField(service, "cacheManager", cacheManager);
        ReflectionTestUtils.setField(service, "mapper", mapper);
        ReflectionTestUtils.setField(service, "chatHistoryMapper", chatHistoryMapper);
        ReflectionTestUtils.setField(service, "chatEventLogMapper", chatEventLogMapper);
        ReflectionTestUtils.setField(service, "deployHost", "https://deploy.example.com");
    }

    @AfterEach
    void tearDown() {
        for (CodeGenTypeEnum type : CodeGenTypeEnum.values()) {
            FileUtil.del(AppProjectContext.of(APP_ID, type).projectRoot().toFile());
        }
        for (String key : List.of("key123", "vuekey", "htmlkey")) {
            FileUtil.del(AppConstant.CODE_DEPLOY_ROOT_DIR + File.separator + key);
        }
    }

    private static void assertBizError(Runnable action, ErrorCode code, String messagePart) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining(messagePart)
                .extracting("code").isEqualTo(code.getCode());
    }

    private static BuildStatusVO buildStatus(String status) {
        BuildStatusVO vo = new BuildStatusVO();
        vo.setAppId(APP_ID);
        vo.setStatus(status);
        return vo;
    }

    @Test
    void createApp_prompt为空_抛参数异常() {
        AppAddRequest request = new AppAddRequest();
        request.setInitPrompt("   ");

        assertBizError(() -> service.createApp(request, User.builder().id(USER_ID).build()),
                ErrorCode.PARAMS_ERROR, "初始化 prompt 不能为空");
        assertBizError(() -> service.createApp(new AppAddRequest(), User.builder().id(USER_ID).build()),
                ErrorCode.PARAMS_ERROR, "初始化 prompt 不能为空");
    }

    @Test
    void createApp_成功_按路由结果保存并截断应用名() {
        String prompt = "帮我做一个非常漂亮的咖啡店官网";
        AppAddRequest request = new AppAddRequest();
        request.setInitPrompt(prompt);
        when(routingService.routeCodeGenType(prompt)).thenReturn(CodeGenTypeEnum.VUE_PROJECT);
        when(mapper.insert(any(App.class), eq(true))).thenAnswer(invocation -> {
            App app = invocation.getArgument(0);
            app.setId(77L);
            return 1;
        });

        Long id = service.createApp(request, User.builder().id(USER_ID).build());

        assertThat(id).isEqualTo(77L);
        ArgumentCaptor<App> captor = ArgumentCaptor.forClass(App.class);
        verify(mapper).insert(captor.capture(), eq(true));
        App saved = captor.getValue();
        assertThat(saved.getUserId()).isEqualTo(USER_ID);
        assertThat(saved.getInitPrompt()).isEqualTo(prompt);
        assertThat(saved.getAppName()).isEqualTo(prompt.substring(0, 12));
        assertThat(saved.getCodeGenType()).isEqualTo(CodeGenTypeEnum.VUE_PROJECT.getValue());
        verify(routingService).routeCodeGenType(prompt);
    }

    @Test
    void createApp_短prompt_应用名保持原样() {
        AppAddRequest request = new AppAddRequest();
        request.setInitPrompt("做个页面");
        when(routingService.routeCodeGenType("做个页面")).thenReturn(CodeGenTypeEnum.HTML);
        when(mapper.insert(any(App.class), eq(true))).thenAnswer(invocation -> {
            App app = invocation.getArgument(0);
            app.setId(78L);
            return 1;
        });

        service.createApp(request, User.builder().id(USER_ID).build());

        ArgumentCaptor<App> captor = ArgumentCaptor.forClass(App.class);
        verify(mapper).insert(captor.capture(), eq(true));
        assertThat(captor.getValue().getAppName()).isEqualTo("做个页面");
    }

    @Test
    void createApp_保存失败_抛操作异常() {
        AppAddRequest request = new AppAddRequest();
        request.setInitPrompt("prompt");
        when(routingService.routeCodeGenType("prompt")).thenReturn(CodeGenTypeEnum.HTML);
        when(mapper.insert(any(App.class), eq(true))).thenReturn(0);

        assertBizError(() -> service.createApp(request, User.builder().id(USER_ID).build()),
                ErrorCode.OPERATION_ERROR, "操作失败");
    }

    @Test
    void getAppVO_null返回null() {
        assertThat(service.getAppVO(null)).isNull();
    }

    @Test
    void getAppVO_有关联用户_返回用户信息() {
        App app = App.builder().id(1L).appName("名称").userId(USER_ID).build();
        User user = User.builder().id(USER_ID).userName("用户").build();
        UserVO userVO = new UserVO();
        userVO.setId(USER_ID);
        userVO.setUserName("用户");
        when(userService.getById(USER_ID)).thenReturn(user);
        when(userService.getUserVO(user)).thenReturn(userVO);

        AppVO vo = service.getAppVO(app);

        assertThat(vo.getId()).isEqualTo(1L);
        assertThat(vo.getAppName()).isEqualTo("名称");
        assertThat(vo.getUser()).isSameAs(userVO);
    }

    @Test
    void getAppVO_无userId_不查询用户() {
        App app = App.builder().id(1L).build();

        AppVO vo = service.getAppVO(app);

        assertThat(vo.getUser()).isNull();
        verify(userService, never()).getById(anyLong());
    }

    @Test
    void getQueryWrapper_null请求_抛参数异常() {
        assertThatThrownBy(() -> service.getQueryWrapper((AppQueryRequest) null))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
    }

    @Test
    void getAppVOList_空列表_返回空列表() {
        assertThat(service.getAppVOList(null)).isEmpty();
        assertThat(service.getAppVOList(List.of())).isEmpty();
        verify(userService, never()).listByIds(anyCollection());
    }

    @Test
    void getAppVOList_批量查询用户并关联_避免逐条查询() {
        App app1 = App.builder().id(1L).userId(1L).build();
        App app2 = App.builder().id(2L).userId(2L).build();
        App app3 = App.builder().id(3L).userId(1L).build();
        when(userService.listByIds(anyCollection())).thenReturn(List.of(
                User.builder().id(1L).build(), User.builder().id(2L).build()));
        when(userService.getUserVO(any(User.class))).thenAnswer(invocation -> {
            User user = invocation.getArgument(0);
            UserVO vo = new UserVO();
            vo.setId(user.getId());
            return vo;
        });

        List<AppVO> result = service.getAppVOList(List.of(app1, app2, app3));

        assertThat(result).hasSize(3);
        assertThat(result.get(0).getUser().getId()).isEqualTo(1L);
        assertThat(result.get(1).getUser().getId()).isEqualTo(2L);
        assertThat(result.get(2).getUser().getId()).isEqualTo(1L);
        verify(userService, times(1)).listByIds(anyCollection());
    }

    @Test
    void deployApp_参数非法_抛异常() {
        User loginUser = User.builder().id(USER_ID).build();
        assertBizError(() -> service.deployApp(null, loginUser), ErrorCode.PARAMS_ERROR, "应用 ID 不能为空");
        assertBizError(() -> service.deployApp(0L, loginUser), ErrorCode.PARAMS_ERROR, "应用 ID 不能为空");
        assertBizError(() -> service.deployApp(1L, null), ErrorCode.NOT_LOGIN_ERROR, "用户未登录");
    }

    @Test
    void deployApp_应用不存在_抛未找到() {
        when(mapper.selectOneById(APP_ID)).thenReturn(null);

        assertBizError(() -> service.deployApp(APP_ID, User.builder().id(USER_ID).build()),
                ErrorCode.NOT_FOUND_ERROR, "应用不存在");
    }

    @Test
    void deployApp_非本人_抛无权限() {
        when(mapper.selectOneById(APP_ID)).thenReturn(App.builder().id(APP_ID).userId(999L).build());

        assertBizError(() -> service.deployApp(APP_ID, User.builder().id(USER_ID).build()),
                ErrorCode.NO_AUTH_ERROR, "无权限部署该应用");
    }

    @Test
    void deployApp_不支持的类型_抛系统异常() {
        when(mapper.selectOneById(APP_ID)).thenReturn(
                App.builder().id(APP_ID).userId(USER_ID).codeGenType("unknown").build());

        assertBizError(() -> service.deployApp(APP_ID, User.builder().id(USER_ID).build()),
                ErrorCode.SYSTEM_ERROR, "不支持的代码生成类型");
    }

    @Test
    void deployApp_代码目录不存在_抛系统异常() {
        when(mapper.selectOneById(APP_ID)).thenReturn(
                App.builder().id(APP_ID).userId(USER_ID).codeGenType("html").build());

        assertBizError(() -> service.deployApp(APP_ID, User.builder().id(USER_ID).build()),
                ErrorCode.SYSTEM_ERROR, "应用代码不存在，请先生成代码");
    }

    @Test
    void deployApp_Vue构建中_拒绝部署() throws IOException {
        Files.createDirectories(AppProjectContext.of(APP_ID, CodeGenTypeEnum.VUE_PROJECT).projectRoot());
        when(mapper.selectOneById(APP_ID)).thenReturn(
                App.builder().id(APP_ID).userId(USER_ID).codeGenType("vue_project").build());
        when(appBuildService.getStatus(APP_ID)).thenReturn(buildStatus(BuildStatusEnum.BUILDING.getValue()));

        assertBizError(() -> service.deployApp(APP_ID, User.builder().id(USER_ID).build()),
                ErrorCode.OPERATION_ERROR, "应用正在构建中");
    }

    @Test
    void deployApp_Vue构建失败_拒绝部署() throws IOException {
        Files.createDirectories(AppProjectContext.of(APP_ID, CodeGenTypeEnum.VUE_PROJECT).projectRoot());
        when(mapper.selectOneById(APP_ID)).thenReturn(
                App.builder().id(APP_ID).userId(USER_ID).codeGenType("vue_project").build());
        when(appBuildService.getStatus(APP_ID)).thenReturn(buildStatus(BuildStatusEnum.FAILED.getValue()));

        assertBizError(() -> service.deployApp(APP_ID, User.builder().id(USER_ID).build()),
                ErrorCode.OPERATION_ERROR, "构建失败，请重新构建后再部署");
    }

    @Test
    void deployApp_Vue尚未构建_拒绝部署() throws IOException {
        Files.createDirectories(AppProjectContext.of(APP_ID, CodeGenTypeEnum.VUE_PROJECT).projectRoot());
        when(mapper.selectOneById(APP_ID)).thenReturn(
                App.builder().id(APP_ID).userId(USER_ID).codeGenType("vue_project").build());
        when(appBuildService.getStatus(APP_ID)).thenReturn(buildStatus(BuildStatusEnum.NOT_BUILT.getValue()));

        assertBizError(() -> service.deployApp(APP_ID, User.builder().id(USER_ID).build()),
                ErrorCode.OPERATION_ERROR, "应用尚未构建");
    }

    @Test
    void deployApp_Vue构建成功但缺少dist产物_拒绝部署() throws IOException {
        Files.createDirectories(AppProjectContext.of(APP_ID, CodeGenTypeEnum.VUE_PROJECT).projectRoot());
        when(mapper.selectOneById(APP_ID)).thenReturn(
                App.builder().id(APP_ID).userId(USER_ID).codeGenType("vue_project").build());
        when(appBuildService.getStatus(APP_ID)).thenReturn(buildStatus(BuildStatusEnum.SUCCESS.getValue()));

        assertBizError(() -> service.deployApp(APP_ID, User.builder().id(USER_ID).build()),
                ErrorCode.SYSTEM_ERROR, "构建产物不存在，请重新构建");
    }

    @Test
    void deployApp_HTML项目_复制文件更新部署信息并触发截图() throws Exception {
        Path sourceRoot = AppProjectContext.of(APP_ID, CodeGenTypeEnum.HTML).projectRoot();
        Files.createDirectories(sourceRoot);
        Files.writeString(sourceRoot.resolve("index.html"), "hello");
        when(mapper.selectOneById(APP_ID)).thenReturn(App.builder()
                .id(APP_ID).userId(USER_ID).codeGenType("html").deployKey("key123").build());
        when(mapper.update(any(App.class), eq(true))).thenReturn(1);
        CountDownLatch cacheCleared = new CountDownLatch(1);
        Cache cache = mock(Cache.class);
        org.mockito.Mockito.doAnswer(invocation -> {
            cacheCleared.countDown();
            return null;
        }).when(cache).clear();
        when(cacheManager.getCache(AppConstant.GOOD_APP_CACHE_NAME)).thenReturn(cache);
        when(screenshotService.generateAndUploadScreenshot(any(), eq(APP_ID))).thenReturn("https://cover/1.jpg");

        String url = service.deployApp(APP_ID, User.builder().id(USER_ID).build());

        assertThat(url).isEqualTo("https://deploy.example.com/key123/");
        Path deployed = Path.of(AppConstant.CODE_DEPLOY_ROOT_DIR, "key123");
        assertThat(Files.readString(deployed.resolve("index.html"))).isEqualTo("hello");
        assertThat(cacheCleared.await(5, TimeUnit.SECONDS)).isTrue();
        verify(screenshotService).generateAndUploadScreenshot(url, APP_ID);
        verify(cache).clear();
        ArgumentCaptor<App> captor = ArgumentCaptor.forClass(App.class);
        verify(mapper, times(2)).update(captor.capture(), eq(true));
        App deployUpdate = captor.getAllValues().get(0);
        assertThat(deployUpdate.getId()).isEqualTo(APP_ID);
        assertThat(deployUpdate.getDeployKey()).isEqualTo("key123");
        assertThat(deployUpdate.getDeployedTime()).isNotNull();
        App coverUpdate = captor.getAllValues().get(1);
        assertThat(coverUpdate.getCover()).isEqualTo("https://cover/1.jpg");
    }

    @Test
    void deployApp_Vue构建成功_部署dist目录而非源码目录() throws Exception {
        Path vueRoot = AppProjectContext.of(APP_ID, CodeGenTypeEnum.VUE_PROJECT).projectRoot();
        Files.createDirectories(vueRoot.resolve("dist"));
        Files.writeString(vueRoot.resolve("dist/index.html"), "built");
        Files.createDirectories(vueRoot.resolve("src"));
        Files.writeString(vueRoot.resolve("src/App.vue"), "source");
        when(mapper.selectOneById(APP_ID)).thenReturn(App.builder()
                .id(APP_ID).userId(USER_ID).codeGenType("vue_project").deployKey("vuekey").build());
        when(appBuildService.getStatus(APP_ID)).thenReturn(buildStatus(BuildStatusEnum.SUCCESS.getValue()));
        when(mapper.update(any(App.class), eq(true))).thenReturn(1);
        CountDownLatch cacheCleared = new CountDownLatch(1);
        Cache cache = mock(Cache.class);
        org.mockito.Mockito.doAnswer(invocation -> {
            cacheCleared.countDown();
            return null;
        }).when(cache).clear();
        when(cacheManager.getCache(AppConstant.GOOD_APP_CACHE_NAME)).thenReturn(cache);
        when(screenshotService.generateAndUploadScreenshot(any(), eq(APP_ID))).thenReturn("https://cover/vue.jpg");

        String url = service.deployApp(APP_ID, User.builder().id(USER_ID).build());

        assertThat(url).isEqualTo("https://deploy.example.com/vuekey/");
        Path deployed = Path.of(AppConstant.CODE_DEPLOY_ROOT_DIR, "vuekey");
        assertThat(Files.readString(deployed.resolve("index.html"))).isEqualTo("built");
        assertThat(Files.exists(deployed.resolve("src"))).isFalse();
        assertThat(cacheCleared.await(5, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void deployApp_清理旧部署目录残留文件() throws Exception {
        Path sourceRoot = AppProjectContext.of(APP_ID, CodeGenTypeEnum.HTML).projectRoot();
        Files.createDirectories(sourceRoot);
        Files.writeString(sourceRoot.resolve("index.html"), "new");
        Path deployed = Path.of(AppConstant.CODE_DEPLOY_ROOT_DIR, "htmlkey");
        Files.createDirectories(deployed);
        Files.writeString(deployed.resolve("stale.js"), "old");
        when(mapper.selectOneById(APP_ID)).thenReturn(App.builder()
                .id(APP_ID).userId(USER_ID).codeGenType("html").deployKey("htmlkey").build());
        when(mapper.update(any(App.class), eq(true))).thenReturn(1);
        CountDownLatch cacheCleared = new CountDownLatch(1);
        Cache cache = mock(Cache.class);
        org.mockito.Mockito.doAnswer(invocation -> {
            cacheCleared.countDown();
            return null;
        }).when(cache).clear();
        when(cacheManager.getCache(AppConstant.GOOD_APP_CACHE_NAME)).thenReturn(cache);
        when(screenshotService.generateAndUploadScreenshot(any(), eq(APP_ID))).thenReturn("https://cover/1.jpg");

        service.deployApp(APP_ID, User.builder().id(USER_ID).build());

        assertThat(Files.exists(deployed.resolve("stale.js"))).isFalse();
        assertThat(Files.readString(deployed.resolve("index.html"))).isEqualTo("new");
        assertThat(cacheCleared.await(5, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void deployApp_更新部署信息失败_抛操作异常且不触发截图() throws Exception {
        Path sourceRoot = AppProjectContext.of(APP_ID, CodeGenTypeEnum.HTML).projectRoot();
        Files.createDirectories(sourceRoot);
        Files.writeString(sourceRoot.resolve("index.html"), "hello");
        when(mapper.selectOneById(APP_ID)).thenReturn(App.builder()
                .id(APP_ID).userId(USER_ID).codeGenType("html").deployKey("key123").build());
        when(mapper.update(any(App.class), eq(true))).thenReturn(0);

        assertBizError(() -> service.deployApp(APP_ID, User.builder().id(USER_ID).build()),
                ErrorCode.OPERATION_ERROR, "更新应用部署信息失败");
        verify(screenshotService, never()).generateAndUploadScreenshot(any(), anyLong());
    }

    @Test
    void removeById_null或非正数_返回false() {
        assertThat(service.removeById(null)).isFalse();
        assertThat(service.removeById(0L)).isFalse();
        assertThat(service.removeById("-1")).isFalse();
        verify(mapper, never()).deleteById(any());
    }

    @Test
    void removeById_删除失败_返回false且不清理关联数据() {
        when(mapper.deleteById(APP_ID)).thenReturn(0);

        boolean result = service.removeById(APP_ID);

        assertThat(result).isFalse();
        verify(registry, never()).requestCancel(anyLong());
        verify(appChatService, never()).releaseAppLock(anyLong());
        verify(chatHistoryService, never()).deleteByAppId(anyLong());
        verify(chatEventLogService, never()).deleteByAppId(anyLong());
    }

    @Test
    void removeById_成功_清理运行态与关联数据() {
        when(mapper.deleteById(APP_ID)).thenReturn(1);

        boolean result = service.removeById(APP_ID);

        assertThat(result).isTrue();
        verify(registry).requestCancel(APP_ID);
        verify(appBuildService).removeStatus(APP_ID);
        verify(registry).remove(APP_ID);
        verify(appChatService).releaseAppLock(APP_ID);
        verify(chatHistoryService).deleteByAppId(APP_ID);
        verify(chatEventLogService).deleteByAppId(APP_ID);
    }

    @Test
    void removeById_部分清理异常_继续清理并返回true() {
        when(mapper.deleteById(APP_ID)).thenReturn(1);
        doThrow(new RuntimeException("cancel fail")).when(registry).requestCancel(APP_ID);
        doThrow(new RuntimeException("build fail")).when(appBuildService).removeStatus(APP_ID);
        doThrow(new RuntimeException("registry fail")).when(registry).remove(APP_ID);
        doThrow(new RuntimeException("history fail")).when(chatHistoryService).deleteByAppId(APP_ID);
        doThrow(new RuntimeException("event fail")).when(chatEventLogService).deleteByAppId(APP_ID);

        boolean result = service.removeById(APP_ID);

        assertThat(result).isTrue();
        verify(appChatService).releaseAppLock(APP_ID);
    }

    @Test
    void fillAdminAppStats_批量填充_无数据应用补0() {
        AppVO withStats = new AppVO();
        withStats.setId(1L);
        AppVO noStats = new AppVO();
        noStats.setId(2L);
        AppStatsVO turnStat = new AppStatsVO();
        turnStat.setAppId(1L);
        turnStat.setTurnCount(5L);
        turnStat.setLastGenTime(java.time.LocalDateTime.of(2026, 12, 21, 9, 0));
        AppStatsVO errorStat = new AppStatsVO();
        errorStat.setAppId(1L);
        errorStat.setErrorCount(2L);
        when(chatHistoryMapper.selectAppTurnStats(any())).thenReturn(List.of(turnStat));
        when(chatEventLogMapper.selectAppErrorCounts(any())).thenReturn(List.of(errorStat));

        service.fillAdminAppStats(List.of(withStats, noStats));

        assertThat(withStats.getTurnCount()).isEqualTo(5L);
        assertThat(withStats.getLastGenTime()).isEqualTo(java.time.LocalDateTime.of(2026, 12, 21, 9, 0));
        assertThat(withStats.getErrorCount()).isEqualTo(2L);
        assertThat(noStats.getTurnCount()).isZero();
        assertThat(noStats.getErrorCount()).isZero();
        assertThat(noStats.getLastGenTime()).isNull();
    }

    @Test
    void fillMyAppStats_填充轮次最近生成与状态_无事件为null() {
        AppVO withStats = new AppVO();
        withStats.setId(1L);
        AppVO noStats = new AppVO();
        noStats.setId(2L);
        AppStatsVO turnStat = new AppStatsVO();
        turnStat.setAppId(1L);
        turnStat.setTurnCount(4L);
        turnStat.setLastGenTime(java.time.LocalDateTime.of(2026, 12, 21, 9, 0));
        AppStatsVO statusStat = new AppStatsVO();
        statusStat.setAppId(1L);
        statusStat.setStatus("failed");
        when(chatHistoryMapper.selectAppTurnStats(any())).thenReturn(List.of(turnStat));
        when(chatEventLogMapper.selectLatestTurnStatus(any())).thenReturn(List.of(statusStat));

        service.fillMyAppStats(List.of(withStats, noStats));

        assertThat(withStats.getTurnCount()).isEqualTo(4L);
        assertThat(withStats.getLastGenTime()).isNotNull();
        assertThat(withStats.getLastTurnStatus()).isEqualTo("failed");
        assertThat(withStats.getErrorCount()).isNull();
        assertThat(noStats.getTurnCount()).isZero();
        assertThat(noStats.getLastTurnStatus()).isNull();
    }
}
