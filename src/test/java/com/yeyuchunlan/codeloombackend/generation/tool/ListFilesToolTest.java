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

class ListFilesToolTest {

    private static final long APP_ID = 810005L;

    private final ListFilesTool tool = new ListFilesTool();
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

    private void touch(String relative) throws IOException {
        Path file = root.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, "x");
    }

    @Test
    void listFiles_列出相对路径并过滤忽略目录与扩展名() throws IOException {
        touch("b.js");
        touch("a.js");
        touch("sub/c.vue");
        touch("node_modules/x.js");
        touch("dist/y.js");
        touch("debug.log");

        String result = tool.listFiles(null, context.memoryId());

        assertThat(result).startsWith("项目文件列表:\n");
        assertThat(result).contains("a.js\n", "b.js\n", "sub/c.vue\n");
        assertThat(result).doesNotContain("node_modules", "dist/", "debug.log");
        assertThat(result.indexOf("a.js")).isLessThan(result.indexOf("b.js"));
        assertThat(result.indexOf("b.js")).isLessThan(result.indexOf("sub/c.vue"));
    }

    @Test
    void listFiles_指定子目录_列出该目录下相对路径() throws IOException {
        touch("sub/c.vue");
        touch("sub/deep/d.js");
        touch("a.js");

        String result = tool.listFiles("sub", context.memoryId());

        assertThat(result).contains("c.vue\n", "deep/d.js\n").doesNotContain("a.js");
    }

    @Test
    void listFiles_目录不存在_返回错误() {
        String result = tool.listFiles("nope", context.memoryId());

        assertThat(result).isEqualTo("错误：目录不存在或不是目录 - nope");
    }

    @Test
    void listFiles_路径穿越_返回失败信息() {
        String result = tool.listFiles("../", context.memoryId());

        assertThat(result).contains("读取目录结构失败: ../").contains("只允许操作当前项目内的相对路径");
    }

    @Test
    void listFiles_超过200个文件_截断并提示() throws IOException {
        Path many = root.resolve("many");
        Files.createDirectories(many);
        for (int i = 0; i < 205; i++) {
            Files.writeString(many.resolve(String.format("f%03d.txt", i)), "x");
        }

        String result = tool.listFiles("many", context.memoryId());

        assertThat(result).contains("[共 205 个文件，仅显示前 200 个；请缩小目录范围，或用 searchFiles 按内容定位]");
        long listed = result.lines().filter(line -> line.startsWith("f")).count();
        assertThat(listed).isEqualTo(200);
    }

    @Test
    void listFiles_空目录_返回空列表头() {
        String result = tool.listFiles(null, context.memoryId());

        assertThat(result).isEqualTo("项目文件列表:\n");
    }

    @Test
    void generateToolExecutedResult_空路径显示根目录() {
        assertThat(tool.generateToolExecutedResult(JSONUtil.createObj().set("relativeDirPath", "")))
                .isEqualTo("[工具调用] 列出文件 根目录");
        assertThat(tool.generateToolExecutedResult(JSONUtil.createObj().set("relativeDirPath", "src")))
                .isEqualTo("[工具调用] 列出文件 src");
    }

    @Test
    void 工具名称与显示名() {
        assertThat(tool.getToolName()).isEqualTo("listFiles");
        assertThat(tool.getDisplayName()).isEqualTo("列出文件");
    }
}
