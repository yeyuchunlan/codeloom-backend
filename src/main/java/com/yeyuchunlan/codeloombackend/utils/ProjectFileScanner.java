package com.yeyuchunlan.codeloombackend.utils;

import lombok.Data;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * 项目文件扫描器：目录按名称剪枝的递归遍历（Hutool loopFiles 的过滤只作用于文件，不剪枝目录）。
 * 忽略规则的唯一实现，listFiles/searchFiles 工具与文件浏览接口共用。
 */
public final class ProjectFileScanner {

    /**
     * 需要忽略的文件和目录名。
     */
    public static final Set<String> IGNORED_NAMES = Set.of(
            "node_modules", ".git", "dist", "build", ".DS_Store",
            ".env", "target", ".mvn", ".idea", ".vscode", "coverage"
    );

    /**
     * 需要忽略的文件扩展名。
     */
    public static final Set<String> IGNORED_EXTENSIONS = Set.of(
            ".log", ".tmp", ".cache", ".lock"
    );

    /**
     * 目录树节点上限。
     */
    public static final int DEFAULT_MAX_NODES = 1000;

    private ProjectFileScanner() {
    }

    /**
     * 文件名或扩展名命中忽略清单时返回 true（构建产物、依赖目录、环境配置等）。
     */
    public static boolean shouldIgnore(String fileName) {
        return IGNORED_NAMES.contains(fileName)
                || IGNORED_EXTENSIONS.stream().anyMatch(fileName::endsWith);
    }

    /**
     * 递归列出目录下所有文件（进入子目录前按目录名剪枝），按路径排序。
     */
    public static List<Path> listFiles(Path root) {
        List<Path> files = new ArrayList<>();
        collectFiles(root.toFile(), files);
        files.sort(Comparator.comparing(Path::toString));
        return files;
    }

    private static void collectFiles(File dir, List<Path> out) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (shouldIgnore(child.getName())) {
                continue;
            }
            if (child.isDirectory()) {
                collectFiles(child, out);
            } else {
                out.add(child.toPath());
            }
        }
    }

    /**
     * 构建目录树（目录优先、同级按名称排序、节点总数封顶）。
     */
    public static List<FileNode> tree(Path root) {
        return buildTree(root, root.toFile(), new int[]{0});
    }

    private static List<FileNode> buildTree(Path root, File dir, int[] budget) {
        List<FileNode> nodes = new ArrayList<>();
        File[] children = dir.listFiles();
        if (children == null) {
            return nodes;
        }
        Arrays.sort(children, Comparator
                .comparing((File file) -> file.isDirectory() ? 0 : 1)
                .thenComparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        for (File child : children) {
            if (budget[0] >= DEFAULT_MAX_NODES) {
                break;
            }
            if (shouldIgnore(child.getName())) {
                continue;
            }
            budget[0]++;
            FileNode node = new FileNode();
            node.setName(child.getName());
            node.setPath(toRelative(root, child.toPath()));
            if (child.isDirectory()) {
                node.setType("dir");
                node.setChildren(buildTree(root, child, budget));
            } else {
                node.setType("file");
            }
            nodes.add(node);
        }
        return nodes;
    }

    private static String toRelative(Path root, Path path) {
        return root.relativize(path).toString().replace('\\', '/');
    }

    @Data
    public static class FileNode {
        private String name;
        private String path;
        private String type;
        private List<FileNode> children;
    }
}
