package com.yeyuchunlan.codeloombackend.integration.deepseek;

import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * DeepSeek 网页抓取管理器
 * 官方文档：https://api-docs.deepseek.com/zh-cn/guides/search/ ，按成功请求计费 5 元/千次，失败/无正文不计费。
 */
@Component
@Slf4j
public class DeepSeekFetchManager {

    private static final String FETCH_URL = "https://api.deepseek.com/v1/tools/fetch";

    /**
     * 抓取请求超时时间（毫秒），服务端需拉取并转换目标页面，比普通 REST 接口慢
     */
    private static final int FETCH_TIMEOUT = 15 * 1000;

    @Resource
    private DeepSeekSearchConfig deepSeekSearchConfig;

    /**
     * 抓取单个网页，返回 Markdown 正文
     *
     * @param url 网页地址（http/https，≤8192 字符，由调用方校验）
     * @return 标题与正文；正文可能为空字符串（目标页无可提取内容）
     */
    public FetchResult fetch(String url) {
        JSONObject requestBody = JSONUtil.createObj().set("url", url);
        int status;
        String responseBody;
        try (HttpResponse response = HttpUtil.createPost(FETCH_URL)
                .header("Authorization", "Bearer " + deepSeekSearchConfig.getApiKey())
                .contentType("application/json")
                .body(requestBody.toString())
                .timeout(FETCH_TIMEOUT)
                .execute()) {
            status = response.getStatus();
            responseBody = response.body();
        }
        if (status != 200) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR, errorMessage(status, responseBody));
        }
        JSONObject json = JSONUtil.parseObj(responseBody);
        return new FetchResult(StrUtil.nullToEmpty(json.getStr("title")), StrUtil.nullToEmpty(json.getStr("content")));
    }

    /**
     * 按官方错误码语义映射为模型可读的提示（4xx 除 408/429 外不应原样重试）
     */
    private String errorMessage(int status, String responseBody) {
        log.warn("DeepSeek 抓取失败: status={}, body={}", status, responseBody);
        return switch (status) {
            case 402 -> "平台余额不足，readUrl 暂不可用，请基于已有资料继续完成页面";
            case 403 -> "抓取被安全策略拒绝（403），该 URL 不可读，请更换来源或使用 searchWeb 的摘要";
            case 404 -> "未能提取到网页正文（可能被拦截或内容类型不支持），请更换 URL 或使用 searchWeb 的摘要";
            case 408, 429, 500, 502, 503, 504 -> "抓取服务暂时不可用（HTTP " + status + "），请稍后重试一次或改用 searchWeb 的摘要";
            default -> "抓取失败（HTTP " + status + "），请检查 URL 是否可公开访问，或改用 searchWeb 的摘要";
        };
    }

    public record FetchResult(String title, String content) {
    }
}