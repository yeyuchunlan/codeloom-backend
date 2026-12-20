package com.yeyuchunlan.codeloombackend.service.impl;

import cn.hutool.core.io.FileUtil;
import com.yeyuchunlan.codeloombackend.generation.builder.VueBuildResult;
import com.yeyuchunlan.codeloombackend.generation.builder.VueProjectBuilder;
import com.yeyuchunlan.codeloombackend.generation.project.AppProjectContext;
import com.yeyuchunlan.codeloombackend.model.enums.BuildStageEnum;
import com.yeyuchunlan.codeloombackend.model.enums.BuildStatusEnum;
import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import com.yeyuchunlan.codeloombackend.model.vo.BuildStatusVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AppBuildServiceImplTest {

    private static final long APP_ID = 830001L;

    private AppBuildServiceImpl service;
    private VueProjectBuilder builder;
    private Path projectRoot;

    @BeforeEach
    void setUp() {
        service = new AppBuildServiceImpl();
        builder = mock(VueProjectBuilder.class);
        ReflectionTestUtils.setField(service, "vueProjectBuilder", builder);
        ReflectionTestUtils.setField(service, "maxConcurrentBuilds", 2);
        ReflectionTestUtils.invokeMethod(service, "initBuildSemaphore");
        projectRoot = AppProjectContext.of(APP_ID, CodeGenTypeEnum.VUE_PROJECT).projectRoot();
        FileUtil.del(projectRoot.toFile());
    }

    @AfterEach
    void tearDown() {
        service.removeStatus(APP_ID);
        FileUtil.del(projectRoot.toFile());
    }

    private BuildStatusVO awaitStatus(String expected, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        BuildStatusVO status = service.getStatus(APP_ID);
        while (!expected.equals(status.getStatus()) && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
            status = service.getStatus(APP_ID);
        }
        return status;
    }

    @Test
    void getStatus_初始未构建_返回NOT_BUILT() {
        BuildStatusVO status = service.getStatus(APP_ID);

        assertThat(status.getAppId()).isEqualTo(APP_ID);
        assertThat(status.getStatus()).isEqualTo(BuildStatusEnum.NOT_BUILT.getValue());
        assertThat(status.getMessage()).isEqualTo("尚未构建");
        assertThat(status.getUpdatedTime()).isNotNull();
    }

    @Test
    void getStatus_磁盘已有dist产物_返回SUCCESS() throws IOException {
        Files.createDirectories(projectRoot.resolve("dist"));
        Files.writeString(projectRoot.resolve("dist/index.html"), "built");

        BuildStatusVO status = service.getStatus(APP_ID);

        assertThat(status.getStatus()).isEqualTo(BuildStatusEnum.SUCCESS.getValue());
        assertThat(status.getMessage()).isEqualTo("检测到已有构建产物");
    }

    @Test
    void streamStatus_首次访问_立即收到当前状态快照() {
        BuildStatusVO first = service.streamStatus(APP_ID).next().block();

        assertThat(first).isNotNull();
        assertThat(first.getStatus()).isEqualTo(BuildStatusEnum.NOT_BUILT.getValue());
    }

    @Test
    void triggerBuild_构建成功_推送阶段并最终变为SUCCESS() throws Exception {
        when(builder.buildProject(anyString(), any())).thenAnswer(invocation -> {
            Consumer<BuildStageEnum> listener = invocation.getArgument(1);
            listener.accept(BuildStageEnum.INSTALLING);
            listener.accept(BuildStageEnum.BUILDING);
            listener.accept(BuildStageEnum.VERIFYING);
            return VueBuildResult.ok();
        });

        BuildStatusVO initial = service.triggerBuild(APP_ID);

        assertThat(initial.getStatus()).isEqualTo(BuildStatusEnum.BUILDING.getValue());
        assertThat(initial.getMessage()).isEqualTo("排队中，等待构建资源");
        BuildStatusVO finalStatus = awaitStatus(BuildStatusEnum.SUCCESS.getValue(), 5000);
        assertThat(finalStatus.getStatus()).isEqualTo(BuildStatusEnum.SUCCESS.getValue());
        assertThat(finalStatus.getMessage()).isEqualTo("构建成功");
        ArgumentCaptor<String> pathCaptor = ArgumentCaptor.forClass(String.class);
        verify(builder).buildProject(pathCaptor.capture(), any());
        assertThat(Path.of(pathCaptor.getValue()).getFileName().toString())
                .isEqualTo("vue_project_" + APP_ID);
    }

    @Test
    void triggerBuild_构建失败_状态为FAILED并带失败原因() throws Exception {
        when(builder.buildProject(anyString(), any())).thenReturn(VueBuildResult.fail("依赖安装失败"));

        service.triggerBuild(APP_ID);

        BuildStatusVO finalStatus = awaitStatus(BuildStatusEnum.FAILED.getValue(), 5000);
        assertThat(finalStatus.getStatus()).isEqualTo(BuildStatusEnum.FAILED.getValue());
        assertThat(finalStatus.getMessage()).isEqualTo("依赖安装失败");
    }

    @Test
    void triggerBuild_构建抛异常_状态为FAILED并提示重试() throws Exception {
        when(builder.buildProject(anyString(), any())).thenThrow(new RuntimeException("boom"));

        service.triggerBuild(APP_ID);

        BuildStatusVO finalStatus = awaitStatus(BuildStatusEnum.FAILED.getValue(), 5000);
        assertThat(finalStatus.getStatus()).isEqualTo(BuildStatusEnum.FAILED.getValue());
        assertThat(finalStatus.getMessage()).isEqualTo("构建异常，请稍后重试");
    }

    @Test
    void triggerBuild_构建中再次触发_合并为一次补构建() throws Exception {
        CountDownLatch firstStarted = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        CountDownLatch secondStarted = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        when(builder.buildProject(anyString(), any())).thenAnswer(invocation -> {
            int n = calls.incrementAndGet();
            if (n == 1) {
                firstStarted.countDown();
                assertThat(releaseFirst.await(5, TimeUnit.SECONDS)).isTrue();
            } else {
                secondStarted.countDown();
            }
            return VueBuildResult.ok();
        });

        BuildStatusVO initial = service.triggerBuild(APP_ID);
        assertThat(initial.getStatus()).isEqualTo(BuildStatusEnum.BUILDING.getValue());
        assertThat(firstStarted.await(5, TimeUnit.SECONDS)).isTrue();

        BuildStatusVO during = service.triggerBuild(APP_ID);
        assertThat(during.getStatus()).isEqualTo(BuildStatusEnum.BUILDING.getValue());
        assertThat(calls.get()).isEqualTo(1);

        releaseFirst.countDown();
        assertThat(secondStarted.await(5, TimeUnit.SECONDS)).isTrue();
        BuildStatusVO finalStatus = awaitStatus(BuildStatusEnum.SUCCESS.getValue(), 5000);

        assertThat(finalStatus.getStatus()).isEqualTo(BuildStatusEnum.SUCCESS.getValue());
        assertThat(calls.get()).isEqualTo(2);
    }

    @Test
    void removeStatus_结束状态流并允许重新创建状态() throws IOException {
        BuildStatusVO initial = service.getStatus(APP_ID);
        Flux<BuildStatusVO> stream = service.streamStatus(APP_ID);

        service.removeStatus(APP_ID);

        List<BuildStatusVO> received = stream.collectList().block();
        assertThat(received).hasSize(1);
        assertThat(received.get(0).getStatus()).isEqualTo(BuildStatusEnum.NOT_BUILT.getValue());
        assertThat(initial.getStatus()).isEqualTo(BuildStatusEnum.NOT_BUILT.getValue());

        Files.createDirectories(projectRoot.resolve("dist"));
        Files.writeString(projectRoot.resolve("dist/index.html"), "built");
        assertThat(service.getStatus(APP_ID).getStatus()).isEqualTo(BuildStatusEnum.SUCCESS.getValue());
    }

    @Test
    void removeStatus_未知应用_不抛异常() {
        service.removeStatus(999999L);
    }
}
