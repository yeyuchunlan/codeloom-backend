package com.yeyuchunlan.codeloombackend.model.dto.search;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 联网搜索结果
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class WebSearchResult {

    /**
     * 网页标题
     */
    private String title;

    /**
     * 网页链接
     */
    private String url;

    /**
     * 与搜索词相关的长摘要（供模型阅读）
     */
    private String summary;

    /**
     * 发布时间，RFC 3339 格式，可能为空
     */
    private String date;
}
