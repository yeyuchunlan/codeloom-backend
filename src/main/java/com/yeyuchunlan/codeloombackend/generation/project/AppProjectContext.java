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
 */
public final class AppProjectContext {

    private static final Set<String> MULTI_FILE_NAMES = Set.of("index.html", "style.css", "script.js");

    private final CodeGenTypeEnum codeGenType;

    private final long appId;

    private AppProjectContext(CodeGenTypeEnum codeGenType, long appId) {
        this.codeGenType = codeGenType;
        this.appId = appId;
    }

    public static AppProjectContext of(long appId, CodeGenTypeEnum codeGenType) {
        if (appId <= 0 || codeGenType == null) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "应用项目上下文无效");
        }
        return new AppProjectContext(codeGenType, appId);
    }

    public static AppProjectContext fromMemoryId(String memoryId) {
        String[] parts = memoryId == null ? new String[0] : memoryId.split(":", -1);
        CodeGenTypeEnum codeGenType = parts.length == 2 ? CodeGenTypeEnum.getEnumByValue(parts[0]) : null;
        if (codeGenType == null || !NumberUtil.isLong(parts[1])) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "应用项目上下文无效: " + memoryId);
        }
        return of(Long.parseLong(parts[1]), codeGenType);
    }

    public String memoryId() {
        return codeGenType.getValue() + ":" + appId;
    }

    public Path projectRoot() {
        return Paths.get(AppConstant.CODE_OUTPUT_ROOT_DIR, codeGenType.getValue() + "_" + appId);
    }

    public long appId() {
        return appId;
    }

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