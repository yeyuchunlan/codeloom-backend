package com.yeyuchunlan.codeloombackend.generation.builder;

import cn.hutool.core.util.RuntimeUtil;
import com.yeyuchunlan.codeloombackend.model.enums.BuildStageEnum;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.File;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Vue 项目构建器
 */
@Slf4j
@Component
public class VueProjectBuilder {

    /**
     * 构建 Vue 项目，并在关键阶段回调构建状态
     *
     * @param projectPath   项目根目录路径
     * @param stageListener 构建阶段监听器
     * @return 构建结果
     */
    public VueBuildResult buildProject(String projectPath, Consumer<BuildStageEnum> stageListener) {
        File projectDir = new File(projectPath);
        if (!projectDir.exists() || !projectDir.isDirectory()) {
            log.error("项目目录不存在: {}", projectPath);
            return VueBuildResult.fail("项目目录不存在");
        }
        // 检查 package.json 是否存在
        File packageJson = new File(projectDir, "package.json");
        if (!packageJson.exists()) {
            log.error("package.json 文件不存在: {}", packageJson.getAbsolutePath());
            return VueBuildResult.fail("项目目录或 package.json 不存在");
        }
        log.info("开始构建 Vue 项目: {}", projectPath);
        // 执行 npm install
        stageListener.accept(BuildStageEnum.INSTALLING);
        if (!executeNpmInstall(projectDir)) {
            log.error("npm install 执行失败");
            return VueBuildResult.fail("依赖安装失败（超时或网络异常）");
        }
        // 执行 npm run build
        stageListener.accept(BuildStageEnum.BUILDING);
        if (!executeNpmBuild(projectDir)) {
            log.error("npm run build 执行失败");
            return VueBuildResult.fail("项目构建失败（npm run build 未成功）");
        }
        // 验证 dist 目录是否生成
        stageListener.accept(BuildStageEnum.VERIFYING);
        File distDir = new File(projectDir, "dist");
        if (!distDir.exists()) {
            log.error("构建完成但 dist 目录未生成: {}", distDir.getAbsolutePath());
            return VueBuildResult.fail("构建完成但未生成 dist 目录");
        }
        log.info("Vue 项目构建成功，dist 目录: {}", distDir.getAbsolutePath());
        return VueBuildResult.ok();
    }

    /**
     * 执行命令
     *
     * @param workingDir     工作目录
     * @param command        命令字符串
     * @param timeoutSeconds 超时时间（秒）
     * @return 是否执行成功
     */
    private boolean executeCommand(File workingDir, String command, int timeoutSeconds) {
        try {
            log.info("在目录 {} 中执行命令: {}", workingDir.getAbsolutePath(), command);
            Process process = RuntimeUtil.exec(
                    null,
                    workingDir,
                    command.split("\\s+") // 命令分割为数组
            );
            // 等待进程完成，设置超时
            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                // 先杀子进程（Windows 下 npm.cmd 会再起 node），再杀父进程
                List<ProcessHandle> descendants = process.descendants().toList();
                descendants.forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
                log.error("命令执行超时（{}秒），已强制终止进程及其 {} 个子进程", timeoutSeconds, descendants.size());
                return false;
            }
            int exitCode = process.exitValue();
            if (exitCode == 0) {
                log.info("命令执行成功: {}", command);
                return true;
            } else {
                log.error("命令执行失败，退出码: {}", exitCode);
                return false;
            }
        } catch (Exception e) {
            log.error("执行命令失败: {}, 错误信息: {}", command, e.getMessage());
            return false;
        }
    }

    /**
     * 执行 npm install 命令
     */
    private boolean executeNpmInstall(File projectDir) {
        log.info("执行 npm install...");
        String command = String.format("%s install", buildCommand("npm"));
        return executeCommand(projectDir, command, 300); // 5分钟超时
    }

    /**
     * 执行 npm run build 命令
     */
    private boolean executeNpmBuild(File projectDir) {
        log.info("执行 npm run build...");
        String command = String.format("%s run build", buildCommand("npm"));
        return executeCommand(projectDir, command, 180); // 3分钟超时
    }

    /**
     * 构建命令
     *
     * @param baseCommand 基础命令
     * @return 构建后的命令
     */
    private String buildCommand(String baseCommand) {
        if (isWindows()) {
            return baseCommand + ".cmd";
        }
        return baseCommand;
    }

    /**
     * 判断当前操作系统是否为 Windows
     *
     * @return 如果是 Windows 系统返回 true，否则返回 false
     */
    private boolean isWindows() {
        return System.getProperty("os.name").toLowerCase().contains("windows");
    }
}
