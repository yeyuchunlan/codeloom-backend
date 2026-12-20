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

class EditFileToolTest {

    private static final long APP_ID = 810002L;

    private final EditFileTool tool = new EditFileTool();
    private AppProjectContext context;
    private Path root;

    @BeforeEach
    void setUp() throws IOException {
        context = AppProjectContext.of(APP_ID, CodeGenTypeEnum.VUE_PROJECT);
        root = context.projectRoot();
        FileUtil.del(root.toFile());
        Files.createDirectories(root);
        Files.writeString(root.resolve("a.txt"), "hello world\nfoo bar\nfoo baz\n");
    }

    @AfterEach
    void tearDown() {
        FileUtil.del(root.toFile());
    }

    @Test
    void editFile_唯一命中_替换并返回成功() throws IOException {
        String result = tool.editFile("a.txt", "hello world", "hi", null, context.memoryId());

        assertThat(result).isEqualTo("文件修改成功: a.txt（替换 1 处）");
        assertThat(Files.readString(root.resolve("a.txt"))).isEqualTo("hi\nfoo bar\nfoo baz\n");
    }

    @Test
    void editFile_oldString为空或null_返回错误且不改文件() throws IOException {
        String resultNull = tool.editFile("a.txt", null, "x", null, context.memoryId());
        String resultEmpty = tool.editFile("a.txt", "", "x", null, context.memoryId());

        assertThat(resultNull).startsWith("错误：oldString 不能为空");
        assertThat(resultEmpty).startsWith("错误：oldString 不能为空");
        assertThat(Files.readString(root.resolve("a.txt"))).isEqualTo("hello world\nfoo bar\nfoo baz\n");
    }

    @Test
    void editFile_HTML模式_不允许修改非index文件() {
        AppProjectContext htmlContext = AppProjectContext.of(APP_ID, CodeGenTypeEnum.HTML);
        try {
            String result = tool.editFile("style.css", "a", "b", null, htmlContext.memoryId());

            assertThat(result).startsWith("错误：当前应用类型不允许修改该文件 - style.css")
                    .contains("只允许：index.html");
        } finally {
            FileUtil.del(htmlContext.projectRoot().toFile());
        }
    }

    @Test
    void editFile_文件不存在_返回错误() {
        String result = tool.editFile("missing.txt", "a", "b", null, context.memoryId());

        assertThat(result).isEqualTo("错误：文件不存在或不是文件 - missing.txt");
    }

    @Test
    void editFile_路径是目录_返回错误() throws IOException {
        Files.createDirectories(root.resolve("sub"));

        String result = tool.editFile("sub", "a", "b", null, context.memoryId());

        assertThat(result).isEqualTo("错误：文件不存在或不是文件 - sub");
    }

    @Test
    void editFile_未找到oldString_返回错误且文件未修改() throws IOException {
        String result = tool.editFile("a.txt", "not-exist", "x", null, context.memoryId());

        assertThat(result).startsWith("错误：文件中未找到与 oldString 完全一致的内容")
                .contains("a.txt");
        assertThat(Files.readString(root.resolve("a.txt"))).isEqualTo("hello world\nfoo bar\nfoo baz\n");
    }

    @Test
    void editFile_多处命中未指定replaceAll_报错并列出行号且不改文件() throws IOException {
        String result = tool.editFile("a.txt", "foo", "qux", null, context.memoryId());
        String resultFalse = tool.editFile("a.txt", "foo", "qux", false, context.memoryId());

        assertThat(result).contains("命中 2 处（行号 2, 3）").contains("未修改");
        assertThat(resultFalse).contains("命中 2 处（行号 2, 3）");
        assertThat(Files.readString(root.resolve("a.txt"))).isEqualTo("hello world\nfoo bar\nfoo baz\n");
    }

    @Test
    void editFile_多处命中且replaceAll为true_全部替换() throws IOException {
        String result = tool.editFile("a.txt", "foo", "qux", true, context.memoryId());

        assertThat(result).isEqualTo("文件修改成功: a.txt（替换 2 处）");
        assertThat(Files.readString(root.resolve("a.txt"))).isEqualTo("hello world\nqux bar\nqux baz\n");
    }

    @Test
    void editFile_唯一命中且replaceAll为true_只替换一处() throws IOException {
        String result = tool.editFile("a.txt", "hello world", "hi", true, context.memoryId());

        assertThat(result).isEqualTo("文件修改成功: a.txt（替换 1 处）");
        assertThat(Files.readString(root.resolve("a.txt"))).isEqualTo("hi\nfoo bar\nfoo baz\n");
    }

    @Test
    void editFile_替换后内容未变化_返回信息且不写文件() throws IOException {
        String before = Files.readString(root.resolve("a.txt"));

        String result = tool.editFile("a.txt", "hello world", "hello world", null, context.memoryId());

        assertThat(result).isEqualTo("信息：替换后文件内容未发生变化 - a.txt");
        assertThat(Files.readString(root.resolve("a.txt"))).isEqualTo(before);
    }

    @Test
    void editFile_跨行替换_替换整段内容() throws IOException {
        Files.writeString(root.resolve("multi.txt"), "a\nb\nc\n");

        String result = tool.editFile("multi.txt", "a\nb", "x", null, context.memoryId());

        assertThat(result).isEqualTo("文件修改成功: multi.txt（替换 1 处）");
        assertThat(Files.readString(root.resolve("multi.txt"))).isEqualTo("x\nc\n");
    }

    @Test
    void editFile_跨行多处命中_行号取起始行() throws IOException {
        Files.writeString(root.resolve("dup.txt"), "x\ny\nx\ny\n");

        String result = tool.editFile("dup.txt", "x\ny", "z", null, context.memoryId());

        assertThat(result).contains("命中 2 处（行号 1, 3）");
    }

    @Test
    void editFile_路径穿越_返回失败信息() {
        String result = tool.editFile("../outside.txt", "a", "b", null, context.memoryId());

        assertThat(result).contains("修改文件失败: ../outside.txt").contains("只允许操作当前项目内的相对路径");
    }

    @Test
    void generateToolExecutedResult_包含工具显示名与路径() {
        String result = tool.generateToolExecutedResult(JSONUtil.createObj().set("relativeFilePath", "src/A.vue"));

        assertThat(result).isEqualTo("[工具调用] 编辑文件 src/A.vue");
    }

    @Test
    void 工具名称与显示名() {
        assertThat(tool.getToolName()).isEqualTo("editFile");
        assertThat(tool.getDisplayName()).isEqualTo("编辑文件");
    }
}
