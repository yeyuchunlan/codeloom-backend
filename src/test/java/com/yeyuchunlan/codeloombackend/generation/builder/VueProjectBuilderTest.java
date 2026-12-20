package com.yeyuchunlan.codeloombackend.generation.builder;

import cn.hutool.core.util.RuntimeUtil;
import com.yeyuchunlan.codeloombackend.model.enums.BuildStageEnum;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class VueProjectBuilderTest {

    @TempDir
    Path tempDir;

    private final VueProjectBuilder builder = new VueProjectBuilder();

    private Path projectWithPackageJson() throws Exception {
        Path dir = tempDir.resolve("project");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("package.json"), "{}");
        return dir;
    }

    private static Process process(boolean finished, int exitCode) throws Exception {
        Process process = mock(Process.class);
        when(process.waitFor(anyLong(), any(TimeUnit.class))).thenReturn(finished);
        when(process.exitValue()).thenReturn(exitCode);
        return process;
    }

    private static void stubRuntime(MockedStatic<RuntimeUtil> runtime, List<Process> processes,
                                    List<String[]> executed) {
        AtomicInteger index = new AtomicInteger();
        runtime.when(() -> RuntimeUtil.exec(isNull(), any(File.class), any(String[].class)))
                .thenAnswer(invocation -> {
                    Object[] args = invocation.getArguments();
                    if (args.length == 3 && args[2] instanceof String[] raw) {
                        executed.add(raw.clone());
                    } else {
                        String[] cmds = new String[args.length - 2];
                        for (int j = 2; j < args.length; j++) {
                            cmds[j - 2] = String.valueOf(args[j]);
                        }
                        executed.add(cmds);
                    }
                    int i = Math.min(index.getAndIncrement(), processes.size() - 1);
                    return processes.get(i);
                });
    }

    @Test
    void 项目目录不存在_返回失败且不回调阶段() {
        List<BuildStageEnum> stages = new ArrayList<>();

        VueBuildResult result = builder.buildProject(tempDir.resolve("missing").toString(), stages::add);

        assertThat(result.success()).isFalse();
        assertThat(result.message()).isEqualTo("项目目录不存在");
        assertThat(stages).isEmpty();
    }

    @Test
    void 缺少package_json_返回失败且不回调阶段() throws Exception {
        Path dir = tempDir.resolve("empty");
        Files.createDirectories(dir);
        List<BuildStageEnum> stages = new ArrayList<>();

        VueBuildResult result = builder.buildProject(dir.toString(), stages::add);

        assertThat(result.success()).isFalse();
        assertThat(result.message()).isEqualTo("项目目录或 package.json 不存在");
        assertThat(stages).isEmpty();
    }

    @Test
    void npmInstall失败_返回依赖安装失败且只回调安装阶段() throws Exception {
        Path dir = projectWithPackageJson();
        List<BuildStageEnum> stages = new ArrayList<>();
        List<String[]> executed = new ArrayList<>();

        try (MockedStatic<RuntimeUtil> runtime = mockStatic(RuntimeUtil.class)) {
            stubRuntime(runtime, List.of(process(true, 1)), executed);

            VueBuildResult result = builder.buildProject(dir.toString(), stages::add);

            assertThat(result.success()).isFalse();
            assertThat(result.message()).isEqualTo("依赖安装失败（超时或网络异常）");
            assertThat(stages).containsExactly(BuildStageEnum.INSTALLING);
            assertThat(executed).hasSize(1);
            String expectedNpm = System.getProperty("os.name").toLowerCase().contains("windows") ? "npm.cmd" : "npm";
            assertThat(executed.get(0)).containsExactly(expectedNpm, "install");
        }
    }

    @Test
    void npmInstall超时_强制终止子进程并返回失败() throws Exception {
        Path dir = projectWithPackageJson();
        Process process = process(false, 0);
        ProcessHandle child = mock(ProcessHandle.class);
        when(process.descendants()).thenReturn(Stream.of(child));

        try (MockedStatic<RuntimeUtil> runtime = mockStatic(RuntimeUtil.class)) {
            stubRuntime(runtime, List.of(process), new ArrayList<>());

            VueBuildResult result = builder.buildProject(dir.toString(), stage -> { });

            assertThat(result.success()).isFalse();
            assertThat(result.message()).isEqualTo("依赖安装失败（超时或网络异常）");
            verify(child).destroyForcibly();
            verify(process).destroyForcibly();
        }
    }

    @Test
    void 命令执行抛异常_返回依赖安装失败() throws Exception {
        Path dir = projectWithPackageJson();
        try (MockedStatic<RuntimeUtil> runtime = mockStatic(RuntimeUtil.class)) {
            runtime.when(() -> RuntimeUtil.exec(isNull(), any(File.class), any(String[].class)))
                    .thenThrow(new RuntimeException("exec fail"));

            VueBuildResult result = builder.buildProject(dir.toString(), stage -> { });

            assertThat(result.success()).isFalse();
            assertThat(result.message()).isEqualTo("依赖安装失败（超时或网络异常）");
        }
    }

    @Test
    void npmBuild失败_返回项目构建失败且回调前两个阶段() throws Exception {
        Path dir = projectWithPackageJson();
        List<BuildStageEnum> stages = new ArrayList<>();
        List<String[]> executed = new ArrayList<>();

        try (MockedStatic<RuntimeUtil> runtime = mockStatic(RuntimeUtil.class)) {
            stubRuntime(runtime, List.of(process(true, 0), process(true, 1)), executed);

            VueBuildResult result = builder.buildProject(dir.toString(), stages::add);

            assertThat(result.success()).isFalse();
            assertThat(result.message()).isEqualTo("项目构建失败（npm run build 未成功）");
            assertThat(stages).containsExactly(BuildStageEnum.INSTALLING, BuildStageEnum.BUILDING);
            assertThat(executed).hasSize(2);
            assertThat(executed.get(1)).endsWith("run", "build");
        }
    }

    @Test
    void 构建成功但未生成dist_返回失败() throws Exception {
        Path dir = projectWithPackageJson();
        List<BuildStageEnum> stages = new ArrayList<>();

        try (MockedStatic<RuntimeUtil> runtime = mockStatic(RuntimeUtil.class)) {
            stubRuntime(runtime, List.of(process(true, 0), process(true, 0)), new ArrayList<>());

            VueBuildResult result = builder.buildProject(dir.toString(), stages::add);

            assertThat(result.success()).isFalse();
            assertThat(result.message()).isEqualTo("构建完成但未生成 dist 目录");
            assertThat(stages).containsExactly(
                    BuildStageEnum.INSTALLING, BuildStageEnum.BUILDING, BuildStageEnum.VERIFYING);
        }
    }

    @Test
    void 构建成功且生成dist_返回成功() throws Exception {
        Path dir = projectWithPackageJson();
        Files.createDirectories(dir.resolve("dist"));
        List<BuildStageEnum> stages = new ArrayList<>();

        try (MockedStatic<RuntimeUtil> runtime = mockStatic(RuntimeUtil.class)) {
            stubRuntime(runtime, List.of(process(true, 0), process(true, 0)), new ArrayList<>());

            VueBuildResult result = builder.buildProject(dir.toString(), stages::add);

            assertThat(result.success()).isTrue();
            assertThat(result.message()).isEqualTo("构建成功");
            assertThat(stages).containsExactly(
                    BuildStageEnum.INSTALLING, BuildStageEnum.BUILDING, BuildStageEnum.VERIFYING);
        }
    }
}
