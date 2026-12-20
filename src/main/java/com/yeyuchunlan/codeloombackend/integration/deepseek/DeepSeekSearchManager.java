package com.yeyuchunlan.codeloombackend.integration.deepseek;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.integration.deepseek.DeepSeekSearchConfig;
import com.yeyuchunlan.codeloombackend.model.search.WebSearchResult;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * DeepSeek 联网搜索管理器
 * 官方文档：https://api-docs.deepseek.com/zh-cn/guides/search/ ，按成功请求计费 5 元/千次，无结果不计费。
 */
@Component
@Slf4j
public class DeepSeekSearchManager {

    private static final String SEARCH_URL = "https://api.deepseek.com/v1/tools/search";

    /**
     * 搜索请求超时时间（毫秒），服务端需检索并生成摘要，比普通 REST 接口慢
     */
    private static final int SEARCH_TIMEOUT = 15 * 1000;

    @Resource
    private DeepSeekSearchConfig deepSeekSearchConfig;

    /**
     * 按关键词联网搜索
     * 只取摘要（summary）不取正文：正文含大量无关内容且单条可达数千字，会撑大模型上下文
     *
     * @param query 搜索关键词
     * @param count 返回条数，1~50；结果可能包含同一来源的不同站点镜像
     * @return 搜索结果列表
     */
    public List<WebSearchResult> search(String query, int count) {
        JSONObject requestBody = JSONUtil.createObj()
                .set("query", query)
                .set("count", count)
                .set("need_content", false);
        String responseBody;
        try (HttpResponse response = HttpUtil.createPost(SEARCH_URL)
                .header("Authorization", "Bearer " + deepSeekSearchConfig.getApiKey())
                .contentType("application/json")
                .body(requestBody.toString())
                .timeout(SEARCH_TIMEOUT)
                .execute()) {
            responseBody = response.body();
        }
        JSONArray results = JSONUtil.parseObj(responseBody).getJSONArray("results");
        if (CollUtil.isEmpty(results)) {
            log.warn("DeepSeek 搜索无结果: query={}", query);
            return new ArrayList<>();
        }
        List<WebSearchResult> searchResults = new ArrayList<>();
        for (int i = 0; i < results.size(); i++) {
            JSONObject item = results.getJSONObject(i);
            searchResults.add(new WebSearchResult(item.getStr("title"), item.getStr("url"),
                    item.getStr("summary"), item.getStr("date")));
        }
        return searchResults;
    }
}
