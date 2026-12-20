package com.yeyuchunlan.codeloombackend.generation.tool;

import com.yeyuchunlan.codeloombackend.generation.project.AppProjectContext;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.generation.image.ImageSearchManager;
import com.yeyuchunlan.codeloombackend.integration.image.ImageAssetManager;
import com.yeyuchunlan.codeloombackend.integration.undraw.UndrawManager;
import com.yeyuchunlan.codeloombackend.model.image.ImageResult;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolMemoryId;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 图片搜索工具
 * 一个工具覆盖照片/插画/矢量/扁平插画：photo/illustration/vector 走 ImageSearchManager（Pixabay/腾讯双源），
 * flat 走 unDraw 换色；关键词级 Redis 缓存跳过搜索与重排，命中后仍转存到当前应用（图片随应用生命周期清理）。
 */
@Slf4j
@Component
public class ImageSearchTool extends BaseTool {

    /**
     * 单轮对话内最多调用次数，防止外部服务故障时模型无限重试
     */
    private static final int MAX_CALLS = 8;

    /**
     * 连续失败达到该次数后强制停止图片获取
     */
    private static final int MAX_CONSECUTIVE_FAILURES = 3;

    /**
     * 合并输出的最大字符数
     */
    private static final int MAX_RESULT_CHARS = 4000;

    /**
     * extraQueries 最多追加的关键词数
     */
    private static final int MAX_EXTRA_QUERIES = 4;

    private static final Set<String> IMAGE_TYPES = Set.of("photo", "illustration", "vector", "flat");

    private static final String CACHE_KEY_PREFIX = "codeloom:img:";

    private static final Duration CACHE_TTL = Duration.ofHours(24);

    /**
     * 停止指令：外部图片服务不可用的降级出口
     */
    private static final String STOP_MESSAGE = "当前会话的图片获取已停止（达到调用上限或连续失败）。"
            + "禁止再调用任何图片工具；请立即使用 CSS 渐变、纯色块或简单图形作为图片位置占位，继续完成页面代码。";

    @Resource
    private ImageSearchManager imageSearchManager;

    @Resource
    private UndrawManager undrawManager;

    @Resource
    private ImageAssetManager imageAssetManager;

    @Resource
    private ToolSessionGuard toolSessionGuard;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Tool("按关键词搜索图片素材，返回可直接使用的图片 URL 列表，用于网站配图（横幅、卡片图、空状态图、LOGO 等）；查文字资料用 searchWeb")
    public String searchImages(
            @P("搜索关键词，用简洁词组描述画面主体，例如：electric car、coffee shop；主体是中文专有名词（游戏角色、人物、品牌）时直接用中文，例如：弗洛洛")
            String query,
            @P(value = "需要的图片总数量，1 到 5，默认 3", required = false)
            Integer count,
            @P(value = "图片类型：写实照片 photo；插画/卡通 illustration；图标/矢量图形 vector；扁平风格插画（可换主色）flat。默认 photo", required = false)
            String imageType,
            @P(value = "追加搜索关键词，逗号分隔，最多 4 个；一次调用覆盖多个画面主体时传入，避免多次调用", required = false)
            String extraQueries,
            @P(value = "网站主色，#RRGGBB，仅 imageType=flat 时用于把插画配色替换为网站主题色", required = false)
            String primaryColor,
            @ToolMemoryId String memoryId
    ) {
        if (StrUtil.isBlank(query)) {
            return "错误：query 不能为空";
        }
        String type = StrUtil.isBlank(imageType) ? "photo" : imageType.trim().toLowerCase();
        if (!IMAGE_TYPES.contains(type)) {
            return "错误：imageType 只能是 photo / illustration / vector / flat";
        }
        if (toolSessionGuard.recordCall(memoryId, getToolName()) > MAX_CALLS) {
            log.warn("图片搜索达到单轮调用上限: {}", memoryId);
            return STOP_MESSAGE;
        }
        int size = count == null ? 3 : Math.max(1, Math.min(count, 5));
        List<String> keywords = parseKeywords(query, extraQueries);
        String color = "flat".equals(type) ? normalizeHexColor(primaryColor) : null;
        long appId = AppProjectContext.fromMemoryId(memoryId).appId();

        JSONArray results = searchAndMerge(keywords, type, color, size, memoryId, appId);
        // flat 全部无结果时回退 illustration（Pixabay/腾讯），保证辅助插画位仍有素材
        if (results.isEmpty() && "flat".equals(type)) {
            results = searchAndMerge(keywords, "illustration", null, size, memoryId, appId);
        }
        if (results.isEmpty()) {
            return buildFailureMessage(memoryId, "没有获取到可用图片。请勿反复搜索，可改用图片占位方案并继续完成页面。");
        }
        toolSessionGuard.recordSuccess(memoryId, getToolName());
        return results.toString();
    }

    /**
     * 逐关键词搜索（先查缓存），合并去重，凑满 count 或达到输出字符上限即停
     */
    private JSONArray searchAndMerge(List<String> keywords, String type, String color,
                                     int count, String memoryId, long appId) {
        JSONArray results = JSONUtil.createArray();
        Set<String> seenUrls = new LinkedHashSet<>();
        int chars = 2;
        for (String keyword : keywords) {
            if (results.size() >= count) {
                break;
            }
            List<ImageResult> items;
            try {
                items = searchOne(keyword, type, color, count - results.size(), memoryId, appId);
            } catch (Exception e) {
                log.error("图片搜索失败: keyword={}, type={}", keyword, type, e);
                continue;
            }
            for (ImageResult item : items) {
                if (results.size() >= count || !seenUrls.add(item.getUrl())) {
                    continue;
                }
                JSONObject entry = JSONUtil.createObj()
                        .set("query", keyword)
                        .set("title", item.getTitle())
                        .set("url", item.getUrl())
                        .set("orientation", item.getOrientation());
                chars += entry.toString().length() + 1;
                if (chars > MAX_RESULT_CHARS) {
                    return results;
                }
                results.add(entry);
            }
        }
        return results;
    }

    /**
     * 单关键词搜索：缓存命中则转存到当前应用后返回（跳过搜索/重排/腾讯付费调用）；
     * 未命中走实时搜索，结果写缓存（缓存的是源应用 COS URL，跨应用命中必须重新转存）
     */
    private List<ImageResult> searchOne(String keyword, String type, String color,
                                        int want, String memoryId, long appId) {
        String cacheKey = CACHE_KEY_PREFIX + type + ":" + keyword + (color != null ? ":" + color : "");
        String cached = null;
        try {
            cached = stringRedisTemplate.opsForValue().get(cacheKey);
        } catch (Exception e) {
            log.warn("读取图片缓存失败，按未命中处理: {}", keyword, e);
        }
        if (cached != null) {
            List<ImageResult> transferred = retransfer(cached, type, appId);
            if (!transferred.isEmpty()) {
                return transferred;
            }
        }
        List<ImageResult> fresh = "flat".equals(type)
                ? searchFlat(keyword, color, want, appId)
                : imageSearchManager.search(keyword, want, type, memoryId, appId);
        if (!fresh.isEmpty()) {
            try {
                stringRedisTemplate.opsForValue().set(cacheKey, JSONUtil.toJsonStr(fresh), CACHE_TTL);
            } catch (Exception e) {
                log.warn("写入图片缓存失败: {}", keyword, e);
            }
        }
        return fresh;
    }

    /**
     * 缓存命中后把源应用的 COS 图片转存到当前应用，避免源应用被清理后本站图裂
     */
    private List<ImageResult> retransfer(String cachedJson, String type, long appId) {
        List<ImageResult> results = new ArrayList<>();
        String category = "flat".equals(type) ? "illustrations" : "photos";
        for (Object obj : JSONUtil.parseArray(cachedJson)) {
            JSONObject item = (JSONObject) obj;
            try {
                String url = imageAssetManager.fetchAndUpload(item.getStr("url"), appId, category);
                results.add(new ImageResult(item.getStr("title"), url, item.getStr("orientation")));
            } catch (Exception e) {
                log.error("缓存图片转存失败: {}", item.getStr("url"), e);
            }
        }
        return results;
    }

    /**
     * flat：unDraw 搜索 + 主色换色转存；无合法主色时按原色转存
     */
    private List<ImageResult> searchFlat(String keyword, String color, int want, long appId) {
        List<ImageResult> results = new ArrayList<>();
        for (ImageResult illustration : undrawManager.search(keyword, want)) {
            try {
                String url = color != null
                        ? undrawManager.uploadRecolored(illustration.getUrl(), color, appId)
                        : imageAssetManager.fetchAndUpload(illustration.getUrl(), appId, "illustrations");
                results.add(new ImageResult(illustration.getTitle(), url, "unknown"));
            } catch (Exception e) {
                log.error("插画转存失败: {}", illustration.getUrl(), e);
            }
        }
        return results;
    }

    /**
     * query + extraQueries 合并去重（逗号/中文逗号分隔），extraQueries 截断到上限
     */
    private List<String> parseKeywords(String query, String extraQueries) {
        Set<String> keywords = new LinkedHashSet<>();
        keywords.add(query.trim());
        if (StrUtil.isNotBlank(extraQueries)) {
            for (String part : extraQueries.split("[,，]")) {
                String keyword = part.trim();
                if (!keyword.isEmpty() && keywords.size() <= MAX_EXTRA_QUERIES) {
                    keywords.add(keyword);
                }
            }
        }
        return new ArrayList<>(keywords);
    }

    /**
     * 校验并规范化 #RRGGBB 色值，非法时返回 null（走原色转存）
     */
    private String normalizeHexColor(String color) {
        if (StrUtil.isBlank(color)) {
            return null;
        }
        String normalized = color.trim().toLowerCase();
        if (normalized.matches("#[0-9a-f]{6}")) {
            return normalized;
        }
        if (normalized.matches("[0-9a-f]{6}")) {
            return "#" + normalized;
        }
        return null;
    }

    /**
     * 记录失败并返回回执，连续失败达到阈值时返回强制停止指令
     */
    private String buildFailureMessage(String memoryId, String message) {
        int failures = toolSessionGuard.recordFailure(memoryId, getToolName());
        return failures >= MAX_CONSECUTIVE_FAILURES ? STOP_MESSAGE : message;
    }

    @Override
    public String getToolName() {
        return "searchImages";
    }

    @Override
    public String getDisplayName() {
        return "搜索图片";
    }

    @Override
    public String generateToolExecutedResult(JSONObject arguments) {
        return String.format("""
                        [工具调用] %s
                        描述：%s
                        数量：%s
                        """,
                getDisplayName(), arguments.getStr("query"), arguments.getStr("count"));
    }
}