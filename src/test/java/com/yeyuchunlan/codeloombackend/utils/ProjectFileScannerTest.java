package com.yeyuchunlan.codeloombackend.utils;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ProjectFileScannerTest {

    @TempDir
    Path tempDir;

    private Path touch(String relativePath) throws IOException {
        Path file = tempDir.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, "x");
        return file;
    }

    private static String relative(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }

    @Test
    void shouldIgnore_命中忽略目录名与扩展名() {
        assertThat(ProjectFileScanner.shouldIgnore("node_modules")).isTrue();
        assertThat(ProjectFileScanner.shouldIgnore(".git")).isTrue();
        assertThat(ProjectFileScanner.shouldIgnore("dist")).isTrue();
        assertThat(ProjectFileScanner.shouldIgnore("build")).isTrue();
        assertThat(ProjectFileScanner.shouldIgnore(".env")).isTrue();
        assertThat(ProjectFileScanner.shouldIgnore("target")).isTrue();
        assertThat(ProjectFileScanner.shouldIgnore("debug.log")).isTrue();
        assertThat(ProjectFileScanner.shouldIgnore("tmp.tmp")).isTrue();
        assertThat(ProjectFileScanner.shouldIgnore("x.cache")).isTrue();
        assertThat(ProjectFileScanner.shouldIgnore("yarn.lock")).isTrue();
        assertThat(ProjectFileScanner.shouldIgnore("src")).isFalse();
        assertThat(ProjectFileScanner.shouldIgnore("App.vue")).isFalse();
        assertThat(ProjectFileScanner.shouldIgnore("index.html")).isFalse();
    }

    @Test
    void listFiles_递归列出并过滤忽略项_按路径排序() throws IOException {
        touch("b.js");
        touch("a.js");
        touch("sub/c.js");
        touch("node_modules/x.js");
        touch("dist/y.js");
        touch("debug.log");
        touch(".env");

        List<String> names = ProjectFileScanner.listFiles(tempDir).stream()
                .map(file -> relative(tempDir, file))
                .toList();

        assertThat(names).containsExactly("a.js", "b.js", "sub/c.js");
    }

    @Test
    void listFiles_目录不存在_返回空列表() {
        assertThat(ProjectFileScanner.listFiles(tempDir.resolve("not-exist"))).isEmpty();
    }

    @Test
    void tree_目录优先且按名称排序_忽略项被剪枝() throws IOException {
        touch("b.txt");
        touch("A.txt");
        touch("zdir/c.txt");
        touch("adir/d.txt");
        touch("node_modules/x.js");
        touch("debug.log");

        List<ProjectFileScanner.FileNode> tree = ProjectFileScanner.tree(tempDir);

        assertThat(tree).extracting(ProjectFileScanner.FileNode::getName)
                .containsExactly("adir", "zdir", "A.txt", "b.txt");
        assertThat(tree).extracting(ProjectFileScanner.FileNode::getType)
                .containsExactly("dir", "dir", "file", "file");
        assertThat(tree.get(0).getPath()).isEqualTo("adir");
        assertThat(tree.get(0).getChildren()).hasSize(1);
        assertThat(tree.get(0).getChildren().get(0).getPath()).isEqualTo("adir/d.txt");
        assertThat(tree.get(0).getChildren().get(0).getType()).isEqualTo("file");
        assertThat(tree.get(3).getPath()).isEqualTo("b.txt");
    }

    @Test
    void tree_目录不存在_返回空列表() {
        assertThat(ProjectFileScanner.tree(tempDir.resolve("not-exist"))).isEmpty();
    }
}
