package com.yeyuchunlan.codeloombackend.generation.project;

import cn.hutool.core.util.NumberUtil;
import com.yeyuchunlan.codeloombackend.constant.AppConstant;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Set;

/**
 * 应用项目上下文，负责解析工具调用对应的项目目录和文件约束。
 * memoryId 固定格式为 {@code codeGenType:appId}，工具通过它定位到具体应用的生成目录。
 */
public final class AppProjectContext {

    private static final Set<String> MULTI_FILE_NAMES = Set.of("index.html", "style.css", "script.js");

    private final CodeGenTypeEnum codeGenType;

    private final long appId;

    private AppProjectContext(CodeGenTypeEnum codeGenType, long appId) {
        this.codeGenType = codeGenType;
        this.appId = appId;
    }

    /**
     * 根据应用 ID 与代码生成类型创建上下文。
     */
    public static AppProjectContext of(long appId, CodeGenTypeEnum codeGenType) {
        if (appId <= 0 || codeGenType == null) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "应用项目上下文无效");
        }
        return new AppProjectContext(codeGenType, appId);
    }

    /**
     * 从 {@code codeGenType:appId} 格式的 memoryId 解析上下文，格式非法时抛业务异常。
     */
    public static AppProjectContext fromMemoryId(String memoryId) {
        String[] parts = memoryId == null ? new String[0] : memoryId.split(":", -1);
        CodeGenTypeEnum codeGenType = parts.length == 2 ? CodeGenTypeEnum.getEnumByValue(parts[0]) : null;
        if (codeGenType == null || !NumberUtil.isLong(parts[1])) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "应用项目上下文无效: " + memoryId);
        }
        return of(Long.parseLong(parts[1]), codeGenType);
    }

    /**
     * 会话标识：{@code codeGenType:appId}。
     */
    public String memoryId() {
        return codeGenType.getValue() + ":" + appId;
    }

    /**
     * 当前应用的代码生成根目录。
     */
    public Path projectRoot() {
        return Paths.get(AppConstant.CODE_OUTPUT_ROOT_DIR, codeGenType.getValue() + "_" + appId);
    }

    /**
     * 应用 ID。
     */
    public long appId() {
        return appId;
    }

    /**
     * 解析工具传入的相对路径：拒绝绝对路径和解析后逃出项目根目录的路径（防路径穿越）。
     */
    public Path resolvePath(String relativeFilePath) {
        Path root = projectRoot().toAbsolutePath().normalize();
        if (relativeFilePath == null || relativeFilePath.isBlank()) {
            return root;
        }
        Path path = Paths.get(relativeFilePath);
        if (path.isAbsolute()) {
            throw new IllegalArgumentException("只允许操作当前项目内的相对路径");
        }
        Path resolved = root.resolve(path).normalize();
        if (!resolved.startsWith(root)) {
            throw new IllegalArgumentException("只允许操作当前项目内的相对路径");
        }
        return resolved;
    }

    /**
     * 按生成类型限制可写文件：HTML 仅 index.html，多文件仅三件套，Vue 工程允许项目内任意相对路径。
     */
    public boolean allowsWrite(String relativeFilePath) {
        if (codeGenType == CodeGenTypeEnum.VUE_PROJECT) {
            return true;
        }
        String normalizedPath = normalizePath(relativeFilePath);
        if (codeGenType == CodeGenTypeEnum.HTML) {
            return "index.html".equals(normalizedPath);
        }
        return MULTI_FILE_NAMES.contains(normalizedPath);
    }

    /**
     * 是否为无构建流程的静态文件项目（HTML / 多文件）。
     */
    public boolean isStaticFileProject() {
        return codeGenType != CodeGenTypeEnum.VUE_PROJECT;
    }

    /**
     * 当前应用类型允许写入的文件清单（写工具拒绝时的提示文案）
     */
    public String allowedWriteFiles() {
        return switch (codeGenType) {
            case HTML -> "index.html";
            case MULTI_FILE -> "index.html、style.css、script.js";
            case VUE_PROJECT -> "任意项目内相对路径";
        };
    }

    private String normalizePath(String relativeFilePath) {
        String normalizedPath = relativeFilePath.replace('\\', '/');
        while (normalizedPath.startsWith("./")) {
            normalizedPath = normalizedPath.substring(2);
        }
        return normalizedPath;
    }
}