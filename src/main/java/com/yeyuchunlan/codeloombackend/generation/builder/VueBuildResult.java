package com.yeyuchunlan.codeloombackend.generation.builder;

/**
 * Vue 项目构建结果
 *
 * @param success 是否成功
 * @param message 用户可见的提示信息
 * @author yeyuchunlan
 */
public record VueBuildResult(boolean success, String message) {

    public static VueBuildResult ok() {
        return new VueBuildResult(true, "构建成功");
    }

    public static VueBuildResult fail(String message) {
        return new VueBuildResult(false, message);
    }
}
