package com.yeyuchunlan.codeloombackend.controller;

import com.yeyuchunlan.codeloombackend.generation.project.AppProjectContext;
import com.yeyuchunlan.codeloombackend.common.BaseResponse;
import com.yeyuchunlan.codeloombackend.common.ResultUtils;
import com.yeyuchunlan.codeloombackend.constant.UserConstant;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.exception.ThrowUtils;
import com.yeyuchunlan.codeloombackend.model.entity.App;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import com.yeyuchunlan.codeloombackend.service.AppService;
import com.yeyuchunlan.codeloombackend.service.ProjectDownloadService;
import com.yeyuchunlan.codeloombackend.service.UserService;
import com.yeyuchunlan.codeloombackend.utils.ProjectFileScanner;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.Data;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 应用文件浏览与下载（只读，供前端代码面板使用）。
 */
@RestController
@RequestMapping("/app")
public class AppFileController {

    /**
     * 文件预览大小上限。
     */
    private static final long MAX_PREVIEW_BYTES = 512 * 1024;

    @Resource
    private AppService appService;

    @Resource
    private UserService userService;

    @Resource
    private ProjectDownloadService projectDownloadService;

    /**
     * 目录树；应用存在但代码目录还不存在时返回空数组（新应用首次打开不报错）。
     */
    @GetMapping("/files/tree")
    public BaseResponse<List<ProjectFileScanner.FileNode>> getFileTree(@RequestParam Long appId,
                                                                       HttpServletRequest request) {
        App app = getOwnedApp(appId, request);
        Path root = resolveProjectRoot(app);
        if (!Files.isDirectory(root)) {
            return ResultUtils.success(List.of());
        }
        return ResultUtils.success(ProjectFileScanner.tree(root));
    }

    /**
     * 文件内容（文本）。
     */
    @GetMapping("/files/content")
    public BaseResponse<FileContent> getFileContent(@RequestParam Long appId,
                                                    @RequestParam String path,
                                                    HttpServletRequest request) {
        App app = getOwnedApp(appId, request);
        Path root = resolveProjectRoot(app).toAbsolutePath().normalize();
        ThrowUtils.throwIf(!Files.isDirectory(root), ErrorCode.NOT_FOUND_ERROR, "应用代码不存在，请先生成代码");
        Path file = resolveSafeFile(root, path);
        ThrowUtils.throwIf(!Files.isRegularFile(file), ErrorCode.NOT_FOUND_ERROR, "文件不存在");
        try {
            long size = Files.size(file);
            ThrowUtils.throwIf(size > MAX_PREVIEW_BYTES, ErrorCode.PARAMS_ERROR, "文件过大，无法预览");
            String content = Files.readString(file, StandardCharsets.UTF_8);
            ThrowUtils.throwIf(content.indexOf('\0') >= 0, ErrorCode.PARAMS_ERROR, "二进制文件不支持预览");
            FileContent vo = new FileContent();
            vo.setPath(toRelative(root, file));
            vo.setSize(size);
            vo.setContent(content);
            return ResultUtils.success(vo);
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "文件读取失败或不是文本文件");
        }
    }

    private App getOwnedApp(Long appId, HttpServletRequest request) {
        ThrowUtils.throwIf(appId == null || appId <= 0, ErrorCode.PARAMS_ERROR, "应用ID无效");
        App app = appService.getById(appId);
        ThrowUtils.throwIf(app == null, ErrorCode.NOT_FOUND_ERROR, "应用不存在");
        User loginUser = userService.getLoginUser(request);
        boolean isAdmin = UserConstant.ADMIN_ROLE.equals(loginUser.getUserRole());
        ThrowUtils.throwIf(!isAdmin && !app.getUserId().equals(loginUser.getId()),
                ErrorCode.NO_AUTH_ERROR, "无权访问该应用文件");
        return app;
    }

    private Path resolveProjectRoot(App app) {
        CodeGenTypeEnum type = CodeGenTypeEnum.getEnumByValue(app.getCodeGenType());
        ThrowUtils.throwIf(type == null, ErrorCode.SYSTEM_ERROR, "不支持的代码生成类型");
        return AppProjectContext.of(app.getId(), type).projectRoot();
    }

    private Path resolveSafeFile(Path root, String relativePath) {
        String normalized = relativePath == null ? "" : relativePath.replace('\\', '/');
        ThrowUtils.throwIf(normalized.isBlank() || normalized.startsWith("/") || normalized.contains("..")
                || normalized.matches("^[A-Za-z]:.*"), ErrorCode.PARAMS_ERROR, "非法文件路径");
        Path file = root.resolve(normalized).normalize();
        ThrowUtils.throwIf(!file.startsWith(root), ErrorCode.PARAMS_ERROR, "非法文件路径");
        return file;
    }

    private String toRelative(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }

    /**
     * 下载应用代码
     *
     * @param appId    应用ID
     * @param request  请求
     * @param response 响应
     */
    @Hidden
    @GetMapping("/download/{appId}")
    public void downloadAppCode(@PathVariable Long appId,
                                HttpServletRequest request,
                                HttpServletResponse response) {
        // 1. 基础校验
        ThrowUtils.throwIf(appId == null || appId <= 0, ErrorCode.PARAMS_ERROR, "应用ID无效");
        // 2. 查询应用信息
        App app = appService.getById(appId);
        ThrowUtils.throwIf(app == null, ErrorCode.NOT_FOUND_ERROR, "应用不存在");
        // 3. 权限校验：只有应用创建者可以下载代码
        User loginUser = userService.getLoginUser(request);
        if (!app.getUserId().equals(loginUser.getId())) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR, "无权限下载该应用代码");
        }
        // 4. 构建应用代码目录路径（生成目录，非部署目录）
        CodeGenTypeEnum codeGenType = CodeGenTypeEnum.getEnumByValue(app.getCodeGenType());
        ThrowUtils.throwIf(codeGenType == null, ErrorCode.SYSTEM_ERROR, "不支持的代码生成类型");
        File sourceDir = AppProjectContext.of(appId, codeGenType).projectRoot().toFile();
        // 5. 检查代码目录是否存在
        ThrowUtils.throwIf(!sourceDir.exists() || !sourceDir.isDirectory(),
                ErrorCode.NOT_FOUND_ERROR, "应用代码不存在，请先生成代码");
        // 6. 生成下载文件名（不建议添加中文内容）
        String downloadFileName = String.valueOf(appId);
        // 7. 调用通用下载服务
        projectDownloadService.downloadProjectAsZip(sourceDir.getPath(), downloadFileName, response);
    }

    @Data
    public static class FileContent {
        private String path;
        private long size;
        private String content;
    }
}
