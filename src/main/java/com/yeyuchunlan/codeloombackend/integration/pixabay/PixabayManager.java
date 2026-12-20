package com.yeyuchunlan.codeloombackend.integration.pixabay;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.CharsetUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.core.util.URLUtil;
import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.integration.pixabay.PixabayConfig;
import com.yeyuchunlan.codeloombackend.model.image.ImageResult;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Pixabay 图片搜索管理器
 * 官方文档：https://pixabay.com/api/docs/ ，免费额度 100 次/分钟
 * 注意：官方禁止永久热链，返回的图片 URL 仅 24 小时有效，调用方必须下载转存。
 */
@Component
@Slf4j
public class PixabayManager {

    /**
     * 图片搜索接口
     */
    private static final String SEARCH_URL = "https://pixabay.com/api/";

    /**
     * 搜索请求超时时间（毫秒），外部图源不可达时快速失败
     */
    private static final int SEARCH_TIMEOUT = 8 * 1000;

    /**
     * 支持的图片类型，其他值回退 all
     */
    private static final Set<String> IMAGE_TYPES = Set.of("photo", "illustration", "vector");

    @Resource
    private PixabayConfig pixabayConfig;

    /**
     * 按关键词搜索图片
     *
     * @param query     搜索关键词
     * @param perPage   期望返回数量
     * @param imageType 图片类型：photo / illustration / vector，其他值按 all 处理
     * @return 图片搜索结果列表
     */
    public List<ImageResult> searchPhotos(String query, int perPage, String imageType) {
        String type = IMAGE_TYPES.contains(imageType) ? imageType : "all";
        // Pixabay 每页最少 3 条，取前 perPage 条返回
        int pageSize = Math.max(3, perPage);
        String url = String.format("%s?key=%s&q=%s&image_type=%s&per_page=%d&safesearch=true",
                SEARCH_URL,
                pixabayConfig.getApiKey(),
                URLUtil.encodeAll(query, CharsetUtil.CHARSET_UTF_8),
                type,
                pageSize);
        String responseBody;
        try (HttpResponse response = HttpUtil.createGet(url).timeout(SEARCH_TIMEOUT).execute()) {
            responseBody = response.body();
        }
        JSONArray hits = JSONUtil.parseObj(responseBody).getJSONArray("hits");
        if (CollUtil.isEmpty(hits)) {
            log.warn("Pixabay 搜索无结果: query={}", query);
            return new ArrayList<>();
        }
        List<ImageResult> photos = new ArrayList<>();
        for (int i = 0; i < Math.min(hits.size(), perPage); i++) {
            JSONObject item = hits.getJSONObject(i);
            // largeImageURL 最大边 1280，兼顾网站显示清晰度与转存体积
            String imageUrl = StrUtil.blankToDefault(item.getStr("largeImageURL"), item.getStr("webformatURL"));
            photos.add(new ImageResult(item.getStr("tags"), imageUrl, "unknown"));
        }
        return photos;
    }
}