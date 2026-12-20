package com.yeyuchunlan.codeloombackend.service;

import com.yeyuchunlan.codeloombackend.model.vo.BuildStatusVO;
import reactor.core.publisher.Flux;

/**
 * Vue 项目构建服务。
 *
 * @author yeyuchunlan
 */
public interface AppBuildService {

    /**
     * 触发构建（异步），同一应用构建中重复触发会合并为一次补构建
     *
     * @param appId 应用 ID
     * @return 当前构建状态
     */
    BuildStatusVO triggerBuild(Long appId);

    /**
     * 获取当前构建状态
     *
     * @param appId 应用 ID
     * @return 构建状态
     */
    BuildStatusVO getStatus(Long appId);

    /**
     * 订阅构建状态变化
     *
     * @param appId 应用 ID
     * @return 状态流，订阅时会先收到当前状态快照
     */
    Flux<BuildStatusVO> streamStatus(Long appId);

    /**
     * 应用删除时清理构建状态
     *
     * @param appId 应用 ID
     */
    void removeStatus(Long appId);
}
