package com.yeyuchunlan.codeloombackend.controller;

import com.yeyuchunlan.codeloombackend.common.BaseResponse;
import com.yeyuchunlan.codeloombackend.common.ResultUtils;
import com.yeyuchunlan.codeloombackend.constant.AppConstant;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.exception.ThrowUtils;
import com.yeyuchunlan.codeloombackend.model.dto.app.AppBuildRequest;
import com.yeyuchunlan.codeloombackend.model.dto.app.AppDeployRequest;
import com.yeyuchunlan.codeloombackend.model.entity.App;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import com.yeyuchunlan.codeloombackend.model.vo.BuildStatusVO;
import com.yeyuchunlan.codeloombackend.service.AppBuildService;
import com.yeyuchunlan.codeloombackend.service.AppService;
import com.yeyuchunlan.codeloombackend.service.UserService;
import com.yeyuchunlan.codeloombackend.utils.JsonUtils;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.time.Duration;

/**
 * 应用构建与部署接口。
 */
@RestController
@RequestMapping("/app")
public class AppBuildController {

    @Resource
    private AppService appService;

    @Resource
    private AppBuildService appBuildService;

    @Resource
    private UserService userService;

    @Resource
    private JsonUtils jsonUtils;

    /**
     * 订阅 Vue 项目构建状态（SSE）
     *
     * @param appId   应用 ID
     * @param request 请求对象
     * @return 构建状态流
     */
    @Hidden
    @GetMapping(value = "/build/status/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> streamBuildStatus(@RequestParam Long appId,
                                                           HttpServletRequest request) {
        ThrowUtils.throwIf(appId == null || appId <= 0, ErrorCode.PARAMS_ERROR, "应用ID无效");
        // 构建状态只读，登录即可查看
        userService.getLoginUser(request);
        getVueApp(appId);
        Flux<ServerSentEvent<String>> statusEvents = appBuildService.streamStatus(appId)
                .map(status -> ServerSentEvent.<String>builder()
                        .event("status")
                        .data(jsonUtils.toJson(status))
                        .build());
        // 心跳注释，避免代理按空闲时间断连；状态流结束（如应用被删除）时心跳也结束
        Flux<ServerSentEvent<String>> heartbeats = Flux.interval(Duration.ofSeconds(15))
                .map(tick -> ServerSentEvent.<String>builder()
                        .comment("heartbeat")
                        .build())
                .takeUntilOther(statusEvents.ignoreElements());
        return Flux.merge(statusEvents, heartbeats);
    }

    /**
     * 获取 Vue 项目构建状态快照
     *
     * @param appId   应用 ID
     * @param request 请求对象
     * @return 构建状态
     */
    @GetMapping("/build/status")
    public BaseResponse<BuildStatusVO> getBuildStatus(@RequestParam Long appId,
                                                      HttpServletRequest request) {
        ThrowUtils.throwIf(appId == null || appId <= 0, ErrorCode.PARAMS_ERROR, "应用ID无效");
        userService.getLoginUser(request);
        getVueApp(appId);
        return ResultUtils.success(appBuildService.getStatus(appId));
    }

    /**
     * 手动重新构建 Vue 项目
     *
     * @param appBuildRequest 构建请求
     * @param request         请求对象
     * @return 当前构建状态
     */
    @PostMapping("/build")
    public BaseResponse<BuildStatusVO> rebuildApp(@RequestBody AppBuildRequest appBuildRequest,
                                                  HttpServletRequest request) {
        ThrowUtils.throwIf(appBuildRequest == null, ErrorCode.PARAMS_ERROR);
        Long appId = appBuildRequest.getAppId();
        ThrowUtils.throwIf(appId == null || appId <= 0, ErrorCode.PARAMS_ERROR, "应用 ID 不能为空");
        User loginUser = userService.getLoginUser(request);
        App app = getVueApp(appId);
        // 仅应用本人可以触发构建
        ThrowUtils.throwIf(!app.getUserId().equals(loginUser.getId()), ErrorCode.NO_AUTH_ERROR, "无权限操作该应用");
        return ResultUtils.success(appBuildService.triggerBuild(appId));
    }

    /**
     * 查询应用并校验是否为 Vue 项目
     */
    private App getVueApp(Long appId) {
        App app = appService.getById(appId);
        ThrowUtils.throwIf(app == null, ErrorCode.NOT_FOUND_ERROR, "应用不存在");
        ThrowUtils.throwIf(!CodeGenTypeEnum.VUE_PROJECT.getValue().equals(app.getCodeGenType()),
                ErrorCode.PARAMS_ERROR, "仅 Vue 项目支持构建");
        return app;
    }

    /**
     * 应用部署
     *
     * @param appDeployRequest 部署请求
     * @param request          请求
     * @return 部署 URL
     */
    @PostMapping("/deploy")
    @CacheEvict(value = AppConstant.GOOD_APP_CACHE_NAME, allEntries = true)
    public BaseResponse<String> deployApp(@RequestBody AppDeployRequest appDeployRequest, HttpServletRequest request) {
        ThrowUtils.throwIf(appDeployRequest == null, ErrorCode.PARAMS_ERROR);
        Long appId = appDeployRequest.getAppId();
        ThrowUtils.throwIf(appId == null || appId <= 0, ErrorCode.PARAMS_ERROR, "应用 ID 不能为空");
        // 获取当前登录用户
        User loginUser = userService.getLoginUser(request);
        // 调用服务部署应用
        String deployUrl = appService.deployApp(appId, loginUser);
        return ResultUtils.success(deployUrl);
    }
}
