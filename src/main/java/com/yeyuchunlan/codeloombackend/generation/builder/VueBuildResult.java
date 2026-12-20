package com.yeyuchunlan.codeloombackend.generation.builder;

/**
 * Vue 项目构建结果。
 *
 * @param success 是否成功
 * @param message 用户可见的提示信息
 * @author yeyuchunlan
 */
public record VueBuildResult(boolean success, String message) {

    /**
     * 构建成功结果。
     */
    public static VueBuildResult ok() {
        return new VueBuildResult(true, "构建成功");
    }

    /**
     * 构建失败结果，message 为用户可见提示。
     */
    public static VueBuildResult fail(String message) {
        return new VueBuildResult(false, message);
    }
}
