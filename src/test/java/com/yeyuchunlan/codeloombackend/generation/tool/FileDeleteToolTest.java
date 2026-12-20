package com.yeyuchunlan.codeloombackend.generation.tool;

import cn.hutool.core.io.FileUtil;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.generation.project.AppProjectContext;
import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class FileDeleteToolTest {

    private static final long APP_ID = 810004L;

    private final FileDeleteTool tool = new FileDeleteTool();
    private AppProjectContext context;
    private Path root;

    @BeforeEach
    void setUp() throws IOException {
        context = AppProjectContext.of(APP_ID, CodeGenTypeEnum.VUE_PROJECT);
        root = context.projectRoot();
        FileUtil.del(root.toFile());
        Files.createDirectories(root);
    }

    @AfterEach
    void tearDown() {
        FileUtil.del(root.toFile());
    }

    @Test
    void deleteFile_普通文件_删除成功() throws IOException {
        Files.writeString(root.resolve("old.js"), "x");

        String result = tool.deleteFile("old.js", context.memoryId());

        assertThat(result).isEqualTo("文件删除成功: old.js");
        assertThat(Files.exists(root.resolve("old.js"))).isFalse();
    }

    @Test
    void deleteFile_文件不存在_返回警告() {
        String result = tool.deleteFile("missing.js", context.memoryId());

        assertThat(result).isEqualTo("警告：文件不存在，无需删除 - missing.js");
    }

    @Test
    void deleteFile_路径是目录_返回错误() throws IOException {
        Files.createDirectories(root.resolve("dir"));

        String result = tool.deleteFile("dir", context.memoryId());

        assertThat(result).isEqualTo("错误：指定路径不是文件，无法删除 - dir");
    }

    @Test
    void deleteFile_重要文件_拒绝删除且文件保留() throws IOException {
        String[] importantFiles = {"package.json", "App.vue", "vite.config.ts", "main.js", "README.md"};
        for (String name : importantFiles) {
            Files.writeString(root.resolve(name), "x");
            String result = tool.deleteFile(name, context.memoryId());
            assertThat(result).as(name).isEqualTo("错误：不允许删除重要文件 - " + name);
            assertThat(Files.exists(root.resolve(name))).as(name).isTrue();
        }
    }

    @Test
    void deleteFile_重要文件大小写不敏感_拒绝删除() throws IOException {
        Files.writeString(root.resolve("app.vue"), "x");

        String result = tool.deleteFile("app.vue", context.memoryId());

        assertThat(result).isEqualTo("错误：不允许删除重要文件 - app.vue");
        assertThat(Files.exists(root.resolve("app.vue"))).isTrue();
    }

    @Test
    void deleteFile_HTML静态项目_不允许删除核心文件() throws IOException {
        AppProjectContext htmlContext = AppProjectContext.of(APP_ID, CodeGenTypeEnum.HTML);
        Path htmlRoot = htmlContext.projectRoot();
        try {
            Files.createDirectories(htmlRoot);
            Files.writeString(htmlRoot.resolve("index.html"), "x");

            String result = tool.deleteFile("index.html", htmlContext.memoryId());

            assertThat(result).isEqualTo("错误：固定文件应用不支持删除核心文件 - index.html");
            assertThat(Files.exists(htmlRoot.resolve("index.html"))).isTrue();
        } finally {
            FileUtil.del(htmlRoot.toFile());
        }
    }

    @Test
    void deleteFile_HTML非核心文件_被写入限制拒绝() {
        AppProjectContext htmlContext = AppProjectContext.of(APP_ID, CodeGenTypeEnum.HTML);
        try {
            String result = tool.deleteFile("style.css", htmlContext.memoryId());

            assertThat(result).startsWith("错误：当前应用类型不允许删除该文件 - style.css")
                    .contains("只允许：index.html");
        } finally {
            FileUtil.del(htmlContext.projectRoot().toFile());
        }
    }

    @Test
    void deleteFile_多文件静态项目_核心文件拒绝删除() throws IOException {
        AppProjectContext multiContext = AppProjectContext.of(APP_ID, CodeGenTypeEnum.MULTI_FILE);
        Path multiRoot = multiContext.projectRoot();
        try {
            Files.createDirectories(multiRoot);
            Files.writeString(multiRoot.resolve("style.css"), "x");

            String result = tool.deleteFile("style.css", multiContext.memoryId());

            assertThat(result).isEqualTo("错误：固定文件应用不支持删除核心文件 - style.css");
            assertThat(Files.exists(multiRoot.resolve("style.css"))).isTrue();
        } finally {
            FileUtil.del(multiRoot.toFile());
        }
    }

    @Test
    void deleteFile_路径穿越_返回失败信息() {
        String result = tool.deleteFile("../outside.txt", context.memoryId());

        assertThat(result).contains("删除文件失败: ../outside.txt").contains("只允许操作当前项目内的相对路径");
    }

    @Test
    void generateToolExecutedResult_包含显示名与路径() {
        String result = tool.generateToolExecutedResult(JSONUtil.createObj().set("relativeFilePath", "old.js"));

        assertThat(result).isEqualTo("[工具调用] 删除文件 old.js");
    }

    @Test
    void 工具名称与显示名() {
        assertThat(tool.getToolName()).isEqualTo("deleteFile");
        assertThat(tool.getDisplayName()).isEqualTo("删除文件");
    }
}
