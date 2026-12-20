package com.yeyuchunlan.codeloombackend.service.impl;

import com.yeyuchunlan.codeloombackend.generation.project.AppProjectContext;
import com.yeyuchunlan.codeloombackend.generation.builder.VueBuildResult;
import com.yeyuchunlan.codeloombackend.generation.builder.VueProjectBuilder;
import com.yeyuchunlan.codeloombackend.model.enums.BuildStageEnum;
import com.yeyuchunlan.codeloombackend.model.enums.BuildStatusEnum;
import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import com.yeyuchunlan.codeloombackend.model.vo.BuildStatusVO;
import com.yeyuchunlan.codeloombackend.service.AppBuildService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import java.io.File;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;

/**
 * Vue 项目构建服务实现。
 *
 * @author yeyuchunlan
 */
@Slf4j
@Service
public class AppBuildServiceImpl implements AppBuildService {

    /**
     * 同时执行的构建数量上限（引擎会再收敛到核数以内），避免多人同时生成时 npm 进程把机器资源打满
     */
    @Value("${codeloom.build.max-concurrent:4}")
    private int maxConcurrentBuilds;

    @Resource
    private VueProjectBuilder vueProjectBuilder;

    private final ConcurrentHashMap<Long, AppBuildState> states = new ConcurrentHashMap<>();
    private Semaphore buildSemaphore;

    @PostConstruct
    private void initBuildSemaphore() {
        int permits = Math.max(1, Math.min(maxConcurrentBuilds, Runtime.getRuntime().availableProcessors()));
        buildSemaphore = new Semaphore(permits, true);
    }

    @Override
    public BuildStatusVO triggerBuild(Long appId) {
        AppBuildState state = getOrCreateState(appId);
        synchronized (state) {
            // 构建中再次触发：合并为当前构建结束后的一次补构建
            if (state.building) {
                state.rebuildRequested = true;
                return state.current;
            }
            state.building = true;
            publish(state, BuildStatusEnum.BUILDING, null, "排队中，等待构建资源");
        }
        Thread.startVirtualThread(() -> executeBuild(state));
        return state.current;
    }

    @Override
    public BuildStatusVO getStatus(Long appId) {
        return getOrCreateState(appId).current;
    }

    @Override
    public Flux<BuildStatusVO> streamStatus(Long appId) {
        return getOrCreateState(appId).sink.asFlux();
    }

    @Override
    public void removeStatus(Long appId) {
        AppBuildState state = states.remove(appId);
        if (state != null) {
            // 结束该应用上仍挂着的 SSE 订阅
            state.sink.tryEmitComplete();
        }
    }

    /**
     * 等待构建名额后执行构建
     */
    private void executeBuild(AppBuildState state) {
        boolean acquired = false;
        try {
            buildSemaphore.acquire();
            acquired = true;
            synchronized (state) {
                // 排队期间应用被删除，直接放弃这次构建
                if (states.get(state.appId) != state) {
                    return;
                }
                // 排队期间到达的触发已经包含在本次构建读取到的文件里
                state.rebuildRequested = false;
                publish(state, BuildStatusEnum.BUILDING, null, "已开始构建");
            }
            runBuildLoop(state);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("Vue 构建等待被中断, appId={}", state.appId);
            synchronized (state) {
                publish(state, BuildStatusEnum.FAILED, null, "构建已取消");
                state.building = false;
            }
        } catch (Throwable e) {
            log.error("Vue 构建执行异常, appId={}", state.appId, e);
            synchronized (state) {
                publish(state, BuildStatusEnum.FAILED, null, "构建异常，请稍后重试");
                state.building = false;
            }
        } finally {
            if (acquired) {
                buildSemaphore.release();
            }
        }
    }

    /**
     * 构建循环：每次构建结束后检查是否有补构建请求
     */
    private void runBuildLoop(AppBuildState state) {
        while (true) {
            VueBuildResult result;
            try {
                result = vueProjectBuilder.buildProject(projectPath(state.appId),
                        stage -> publish(state, BuildStatusEnum.BUILDING, stage, stageText(stage)));
            } catch (Exception e) {
                log.error("Vue 项目构建异常, appId={}", state.appId, e);
                result = VueBuildResult.fail("构建异常，请稍后重试");
            }
            boolean rebuild;
            synchronized (state) {
                rebuild = state.rebuildRequested;
                state.rebuildRequested = false;
                if (rebuild) {
                    // 构建期间代码又有更新，不对外暴露这次中间结果，直接继续构建
                    publish(state, BuildStatusEnum.BUILDING, null, "代码已更新，正在重新构建");
                } else {
                    publish(state, result.success() ? BuildStatusEnum.SUCCESS : BuildStatusEnum.FAILED,
                            null, result.message());
                    state.building = false;
                }
            }
            if (!rebuild) {
                return;
            }
        }
    }

    /**
     * 状态首次被访问时从磁盘推断，保证订阅者能立刻收到快照
     */
    private AppBuildState getOrCreateState(Long appId) {
        return states.computeIfAbsent(appId, id -> {
            AppBuildState state = new AppBuildState(id);
            state.current = resolveFromDisk(id);
            state.sink.tryEmitNext(state.current);
            return state;
        });
    }

    /**
     * 根据 dist 是否存在推断初始状态（进程重启后使用）
     */
    private BuildStatusVO resolveFromDisk(Long appId) {
        File distIndex = new File(projectPath(appId), "dist" + File.separator + "index.html");
        if (distIndex.exists()) {
            return buildStatusVO(appId, BuildStatusEnum.SUCCESS, null, "检测到已有构建产物");
        }
        return buildStatusVO(appId, BuildStatusEnum.NOT_BUILT, null, "尚未构建");
    }

    private void publish(AppBuildState state, BuildStatusEnum status, BuildStageEnum stage, String message) {
        BuildStatusVO vo = buildStatusVO(state.appId, status, stage, message);
        synchronized (state) {
            state.current = vo;
            Sinks.EmitResult emitResult = state.sink.tryEmitNext(vo);
            if (emitResult.isFailure()) {
                log.warn("推送构建状态失败, appId={}, result={}", state.appId, emitResult);
            }
        }
    }

    private BuildStatusVO buildStatusVO(Long appId, BuildStatusEnum status, BuildStageEnum stage, String message) {
        BuildStatusVO vo = new BuildStatusVO();
        vo.setAppId(appId);
        vo.setStatus(status.getValue());
        vo.setStage(stage == null ? null : stage.getValue());
        vo.setMessage(message);
        vo.setUpdatedTime(System.currentTimeMillis());
        return vo;
    }

    private String stageText(BuildStageEnum stage) {
        return switch (stage) {
            case INSTALLING -> "正在安装依赖";
            case BUILDING -> "正在构建项目";
            case VERIFYING -> "正在校验构建产物";
        };
    }

    private String projectPath(Long appId) {
        return AppProjectContext.of(appId, CodeGenTypeEnum.VUE_PROJECT).projectRoot().toString();
    }

    /**
     * 单个应用的构建状态
     */
    private static class AppBuildState {

        private final Long appId;
        private final Sinks.Many<BuildStatusVO> sink = Sinks.many().replay().limit(1);
        private volatile BuildStatusVO current;
        /**
         * 以下字段由 state 对象锁保护
         */
        private boolean building;
        private boolean rebuildRequested;

        private AppBuildState(Long appId) {
            this.appId = appId;
        }
    }
}
