package com.yeyuchunlan.codeloombackend.service;

import com.mybatisflex.core.query.QueryWrapper;
import com.mybatisflex.core.service.IService;
import com.yeyuchunlan.codeloombackend.model.dto.app.AppAddRequest;
import com.yeyuchunlan.codeloombackend.model.dto.app.AppQueryRequest;
import com.yeyuchunlan.codeloombackend.model.entity.App;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.vo.AppVO;
import reactor.core.publisher.Flux;

import java.util.List;

/**
 * 应用 服务层。
 *
 * @author yeyuchunlan
 */
public interface AppService extends IService<App> {

    /**
     * 创建应用
     *
     * @param appAddRequest 创建参数
     * @param loginUser     登录用户
     * @return 应用id
     */
    Long createApp(AppAddRequest appAddRequest, User loginUser);

    /**
     * 关联查询app对应的用户信息
     *
     * @param app 实体对象。
     * @return VO对象。
     */
    AppVO getAppVO(App app);


    /**
     * 将查询参数请求转换成queryWrapper查询条件
     *
     * @param appQueryRequest 查询参数
     * @return 查询条件
     */
    QueryWrapper getQueryWrapper(AppQueryRequest appQueryRequest);

    /**
     * 关联查询app对应的用户信息（列表）
     *
     * @param appList 实体对象列表
     * @return VO对象列表
     */
    List<AppVO> getAppVOList(List<App> appList);

    /**
     * 聊天生成代码
     *
     * @param appId     应用id
     * @param message   消息
     * @param loginUser 登录用户
     * @return 代码
     */
    Flux<String> chatToGenCode(Long appId, String message, User loginUser);

    /**
     * 停止当前应用的生成（仅本人）。
     *
     * @param appId     应用id
     * @param loginUser 登录用户
     * @return 是否确实取消了运行中的生成
     */
    boolean cancelGeneration(Long appId, User loginUser);

    /**
     * 部署应用
     *
     * @param appId     应用id
     * @param loginUser 登录用户
     * @return 部署结果
     */
    String deployApp(Long appId, User loginUser);

    /**
     * 异步生成应用截图
     *
     * @param appId  应用id
     * @param appUrl 应用url
     */
    void generateAppScreenshotAsync(Long appId, String appUrl);
}
