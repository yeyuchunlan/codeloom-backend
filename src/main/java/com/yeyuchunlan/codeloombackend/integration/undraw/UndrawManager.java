package com.yeyuchunlan.codeloombackend.integration.undraw;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.CharsetUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.URLUtil;
import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.integration.image.ImageAssetManager;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.exception.ThrowUtils;
import com.yeyuchunlan.codeloombackend.model.image.ImageResult;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * unDraw 插画搜索管理器
 * unDraw 无官方 API，通过其 Next.js 数据接口获取插画（内容免费、无需署名）。
 */
@Component
@Slf4j
public class UndrawManager {

    /**
     * 插画站首页，用于提取当前构建号
     */
    private static final String HOME_URL = "https://undraw.co/illustrations";

    /**
     * 搜索数据接口模板（buildId / 路径词 / 查询词）
     */
    private static final String SEARCH_URL_TEMPLATE =
            "https://undraw.co/_next/data/%s/search/%s.json?term=%s";

    /**
     * 首页 HTML 中的构建号正则
     */
    private static final Pattern BUILD_ID_PATTERN = Pattern.compile("\"buildId\":\"([^\"]+)\"");

    /**
     * 请求超时时间（毫秒）
     */
    private static final int REQUEST_TIMEOUT = 30 * 1000;

    /**
     * unDraw 插画自带调色板：主色紫罗兰与粉色点缀，与多数网站风格冲突，需替换为站点主色
     */
    private static final Pattern PALETTE_PRIMARY = Pattern.compile("#6c63ff", Pattern.CASE_INSENSITIVE);
    private static final Pattern PALETTE_ACCENT = Pattern.compile("#ff6584", Pattern.CASE_INSENSITIVE);

    /**
     * Next.js 构建号，随站点部署变化，失效时刷新
     */
    private volatile String buildId;

    @Resource
    private ImageAssetManager imageAssetManager;

    /**
     * 按关键词搜索插画
     *
     * @param term 英文关键词
     * @param count 返回数量
     * @return 插画搜索结果列表（media 为 SVG 直链）
     */
    public List<ImageResult> search(String term, int count) {
        String body = requestSearch(term);
        if (body == null) {
            // 构建号可能已随站点重新部署失效，刷新后重试一次
            buildId = null;
            body = requestSearch(term);
        }
        ThrowUtils.throwIf(body == null, ErrorCode.OPERATION_ERROR, "unDraw 插画搜索失败，请稍后重试");
        JSONArray results = JSONUtil.parseObj(body).getJSONObject("pageProps").getJSONArray("initialResults");
        if (CollUtil.isEmpty(results)) {
            return Collections.emptyList();
        }
        List<ImageResult> illustrations = new ArrayList<>();
        for (int i = 0; i < Math.min(results.size(), count); i++) {
            JSONObject item = results.getJSONObject(i);
            illustrations.add(new ImageResult(item.getStr("title"), item.getStr("media"), "unknown"));
        }
        return illustrations;
    }

    /**
     * 下载插画 SVG，把默认紫罗兰主色与粉色点缀替换为指定颜色后转存对象存储
     *
     * @param svgUrl       SVG 直链
     * @param primaryColor 目标颜色（#RRGGBB）
     * @param appId        应用 ID
     * @return 对象存储访问 URL
     */
    public String uploadRecolored(String svgUrl, String primaryColor, long appId) {
        String svg;
        try (HttpResponse response = HttpUtil.createGet(svgUrl).timeout(REQUEST_TIMEOUT).execute()) {
            ThrowUtils.throwIf(!response.isOk(), ErrorCode.OPERATION_ERROR, "插画下载失败: " + svgUrl);
            svg = response.body();
        }
        String recolored = PALETTE_PRIMARY.matcher(svg).replaceAll(primaryColor);
        recolored = PALETTE_ACCENT.matcher(recolored).replaceAll(primaryColor);
        File tempFile = FileUtil.file(FileUtil.getTmpDirPath(),
                "illustration_" + IdUtil.fastSimpleUUID() + ".svg");
        try {
            FileUtil.writeUtf8String(recolored, tempFile);
            return imageAssetManager.upload(tempFile, "apps/" + appId + "/images/illustrations", "svg");
        } finally {
            FileUtil.del(tempFile);
        }
    }

    /**
     * 请求搜索数据接口，失败返回 null
     */
    private String requestSearch(String term) {
        try {
            String encodedTerm = URLUtil.encodeAll(term, CharsetUtil.CHARSET_UTF_8);
            String url = String.format(SEARCH_URL_TEMPLATE, resolveBuildId(), encodedTerm, encodedTerm);
            try (HttpResponse response = HttpUtil.createGet(url).timeout(REQUEST_TIMEOUT).execute()) {
                return response.isOk() ? response.body() : null;
            }
        } catch (Exception e) {
            log.warn("unDraw 搜索请求异常: {}", term, e);
            return null;
        }
    }

    /**
     * 获取构建号，无缓存时从首页提取
     */
    private String resolveBuildId() {
        if (buildId == null) {
            String homePage;
            try (HttpResponse response = HttpUtil.createGet(HOME_URL).timeout(REQUEST_TIMEOUT).execute()) {
                homePage = response.body();
            }
            Matcher matcher = BUILD_ID_PATTERN.matcher(homePage);
            ThrowUtils.throwIf(!matcher.find(), ErrorCode.OPERATION_ERROR, "unDraw 页面解析失败");
            buildId = matcher.group(1);
            log.info("unDraw 构建号已更新: {}", buildId);
        }
        return buildId;
    }
}