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

class SearchFilesToolTest {

    private static final long APP_ID = 810006L;

    private final SearchFilesTool tool = new SearchFilesTool();
    private AppProjectContext context;
    private Path root;

    @BeforeEach
    void setUp() throws IOException {
        context = AppProjectContext.of(APP_ID, CodeGenTypeEnum.VUE_PROJECT);
        root = context.projectRoot();
        FileUtil.del(root.toFile());
        Files.createDirectories(root);
        Files.writeString(root.resolve("a.js"), "const foo = 1;\nconsole.log(foo);\n");
        Files.createDirectories(root.resolve("sub"));
        Files.writeString(root.resolve("sub/b.vue"), "<template>\n  <div>foo</div>\n</template>\n");
        Files.write(root.resolve("bin.dat"), new byte[]{'f', 'o', 'o', 0, 'x'});
    }

    @AfterEach
    void tearDown() {
        FileUtil.del(root.toFile());
    }

    @Test
    void searchFiles_空pattern_返回错误() {
        assertThat(tool.searchFiles("  ", null, null, null, null, context.memoryId()))
                .isEqualTo("错误：pattern 不能为空");
    }

    @Test
    void searchFiles_非法正则_返回错误并提示转义() {
        String result = tool.searchFiles("[", null, null, null, null, context.memoryId());

        assertThat(result).startsWith("错误：正则表达式不合法").contains("需转义");
    }

    @Test
    void searchFiles_非法glob_返回错误() {
        String result = tool.searchFiles("foo", null, "[", null, null, context.memoryId());

        assertThat(result).startsWith("错误：filePattern 不合法 - [");
    }

    @Test
    void searchFiles_路径不存在_返回错误() {
        String result = tool.searchFiles("foo", "nope", null, null, null, context.memoryId());

        assertThat(result).isEqualTo("错误：路径不存在 - nope");
    }

    @Test
    void searchFiles_无命中_返回提示() {
        String result = tool.searchFiles("zzz", null, null, null, null, context.memoryId());

        assertThat(result).startsWith("没有命中。");
    }

    @Test
    void searchFiles_命中返回路径行号内容_跳过二进制文件() {
        String result = tool.searchFiles("foo", null, null, null, null, context.memoryId());

        assertThat(result)
                .contains("a.js:1: const foo = 1;\n")
                .contains("a.js:2: console.log(foo);\n")
                .contains("sub/b.vue:2:   <div>foo</div>\n")
                .doesNotContain("bin.dat");
    }

    @Test
    void searchFiles_上下文行_包含前后行且带连字符行号() {
        String result = tool.searchFiles("console\\.log", null, null, 1, null, context.memoryId());

        assertThat(result)
                .contains("a.js:1- const foo = 1;\n")
                .contains("a.js:2: console.log(foo);\n")
                .contains("a.js:3- \n");
    }

    @Test
    void searchFiles_上下文行超过2_按2处理() throws IOException {
        Files.writeString(root.resolve("multi.js"), "l1\nl2\nl3\nl4\nl5\n");

        String result = tool.searchFiles("l3", "multi.js", null, 99, null, context.memoryId());

        assertThat(result)
                .contains("multi.js:1- l1\n")
                .contains("multi.js:2- l2\n")
                .contains("multi.js:3: l3\n")
                .contains("multi.js:4- l4\n")
                .contains("multi.js:5- l5\n");
    }

    @Test
    void searchFiles_上下文行为负数_按0处理() throws IOException {
        Files.writeString(root.resolve("neg.js"), "l1\nl2\nl3\n");

        String result = tool.searchFiles("l2", "neg.js", null, -5, null, context.memoryId());

        assertThat(result).isEqualTo("neg.js:2: l2\n");
    }

    @Test
    void searchFiles_filePattern过滤_只搜匹配文件名() {
        String result = tool.searchFiles("foo", null, "*.vue", null, null, context.memoryId());

        assertThat(result).contains("sub/b.vue:2:").doesNotContain("a.js");
    }

    @Test
    void searchFiles_maxResults限制命中条数() {
        String result = tool.searchFiles("foo", null, null, null, 1, context.memoryId());

        assertThat(result).isEqualTo("a.js:1: const foo = 1;\n");
    }

    @Test
    void searchFiles_搜索单个文件路径() {
        String result = tool.searchFiles("foo", "a.js", null, null, null, context.memoryId());

        assertThat(result)
                .contains("a.js:1: const foo = 1;\n")
                .contains("a.js:2: console.log(foo);\n")
                .doesNotContain("sub/b.vue");
    }

    @Test
    void searchFiles_CRLF内容_去掉行尾回车() throws IOException {
        Files.writeString(root.resolve("crlf.js"), "foo\r\nbar\r\n");

        String result = tool.searchFiles("foo", "crlf.js", null, null, null, context.memoryId());

        assertThat(result).isEqualTo("crlf.js:1: foo\n");
    }

    @Test
    void searchFiles_结果超出长度上限_截断并提示() throws IOException {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            sb.append("foo").append("x".repeat(600)).append('\n');
        }
        Files.writeString(root.resolve("long.js"), sb.toString());

        String result = tool.searchFiles("foo", "long.js", null, null, null, context.memoryId());

        assertThat(result).contains("[结果已截断（命中 7 条或超出长度上限）");
        assertThat(result.length()).isLessThan(4300);
    }

    @Test
    void searchFiles_路径穿越_返回失败信息() {
        String result = tool.searchFiles("foo", "../", null, null, null, context.memoryId());

        assertThat(result).contains("搜索文件内容失败").contains("只允许操作当前项目内的相对路径");
    }

    @Test
    void generateToolExecutedResult_包含显示名与pattern() {
        assertThat(tool.generateToolExecutedResult(JSONUtil.createObj().set("pattern", "fetchData|handleSubmit")))
                .isEqualTo("[工具调用] 搜索文件内容 fetchData|handleSubmit");
    }

    @Test
    void 工具名称与显示名() {
        assertThat(tool.getToolName()).isEqualTo("searchFiles");
        assertThat(tool.getDisplayName()).isEqualTo("搜索文件内容");
    }
}
