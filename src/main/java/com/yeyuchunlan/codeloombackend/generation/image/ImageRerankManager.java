package com.yeyuchunlan.codeloombackend.generation.image;

import cn.hutool.core.codec.Base64;
import cn.hutool.core.io.resource.ResourceUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.model.image.ImageCandidate;
import com.yeyuchunlan.codeloombackend.utils.SpringContextUtil;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.Content;
import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 搜图视觉重排管理器
 * 一次 VLM 调用看缩略图筛选候选并生成画面描述；失败返回 null，由编排层降级为规则排序。
 */
@Component
@Slf4j
public class ImageRerankManager {

    private static final String SYSTEM_PROMPT =
            ResourceUtil.readStr("prompt/image-rerank-system-prompt.txt", StandardCharsets.UTF_8);

    /**
     * 缩略图下载超时（毫秒），单张失败跳过不阻塞重排
     */
    private static final int DOWNLOAD_TIMEOUT = 8 * 1000;

    /**
     * 视觉重排结果：选中编号（1 起）与对应画面描述
     */
    public record RerankResult(List<Integer> selected, Map<Integer, String> descriptions) {
    }

    /**
     * 对候选图片做一次视觉重排
     *
     * @param query      搜索关键词
     * @param imageType  图片类型（photo/illustration/vector）
     * @param count      期望选中的张数
     * @param candidates 候选列表（已清洗，编号即列表顺序 +1）
     * @return 重排结果；调用失败、超时或输出非法时返回 null
     */
    public RerankResult rerank(String query, String imageType, int count, List<ImageCandidate> candidates) {
        if (candidates.isEmpty()) {
            return null;
        }
        try {
            // 服务端下载缩略图转 base64 送入 VLM：DashScope 拉取外部 URL 不稳定（实测 Failed to download multimodal content）
            List<Integer> fetchedIndexes = new ArrayList<>();
            List<Content> contents = new ArrayList<>();
            contents.add(TextContent.from(StrUtil.format(
                    "搜索需求：{}；图片类型：{}；最多选 {} 张。候选图片按顺序编号如下：", query, imageType, count)));
            for (int i = 0; i < candidates.size(); i++) {
                byte[] bytes = downloadThumbnail(candidates.get(i).getThumbnailUrl());
                if (bytes == null) {
                    continue;
                }
                String mime = sniffMime(bytes);
                if (mime == null) {
                    log.warn("重排缩略图格式非法，跳过该候选: {}", candidates.get(i).getThumbnailUrl());
                    continue;
                }
                fetchedIndexes.add(i);
                contents.add(TextContent.from("图片" + fetchedIndexes.size() + "："));
                contents.add(ImageContent.from(Base64.encode(bytes), mime));
            }
            if (fetchedIndexes.isEmpty()) {
                return null;
            }
            ChatModel chatModel = SpringContextUtil.getBean("visionChatModelPrototype", ChatModel.class);
            List<ChatMessage> messages = List.of(
                    SystemMessage.from(SYSTEM_PROMPT),
                    UserMessage.from(contents));
            String text = chatModel.chat(ChatRequest.builder().messages(messages).build())
                    .aiMessage().text();
            RerankResult parsed = parseResult(text, fetchedIndexes.size(), count);
            if (parsed == null) {
                return null;
            }
            // VLM 编号是下载成功子集的序号，映射回原候选编号（1 起）
            List<Integer> selected = new ArrayList<>();
            Map<Integer, String> descriptions = new LinkedHashMap<>();
            for (Integer no : parsed.selected()) {
                int origIndex = fetchedIndexes.get(no - 1) + 1;
                selected.add(origIndex);
                String description = parsed.descriptions().get(no);
                if (description != null) {
                    descriptions.put(origIndex, description);
                }
            }
            return new RerankResult(selected, descriptions);
        } catch (Exception e) {
            log.warn("视觉重排失败，降级为规则排序: query={}", query, e);
            return null;
        }
    }

    private byte[] downloadThumbnail(String url) {
        try (HttpResponse response = HttpRequest.get(url).timeout(DOWNLOAD_TIMEOUT).execute()) {
            if (!response.isOk()) {
                return null;
            }
            return response.bodyBytes();
        } catch (Exception e) {
            log.warn("重排缩略图下载失败，跳过该候选: {}", url);
            return null;
        }
    }

    /**
     * 按魔数判断图片 MIME（缩略图 URL 后缀不可靠）；非 JPEG/PNG/WEBP 返回 null，
     * 防止把错误页等非法内容送入 VLM 导致整次请求被拒
     */
    private String sniffMime(byte[] bytes) {
        if (bytes.length > 12 && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return "image/webp";
        }
        if (bytes.length > 8 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G') {
            return "image/png";
        }
        if (bytes.length > 3 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        return null;
    }

    /**
     * 解析 VLM 输出；越界编号丢弃，解析失败视同调用失败
     */
    private RerankResult parseResult(String text, int candidateSize, int count) {
        if (StrUtil.isBlank(text)) {
            return null;
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        JSONObject json = JSONUtil.parseObj(text.substring(start, end + 1));
        JSONArray selectedArray = json.getJSONArray("selected");
        if (selectedArray == null) {
            return null;
        }
        Set<Integer> selected = new LinkedHashSet<>();
        for (int i = 0; i < selectedArray.size() && selected.size() < count; i++) {
            int index = selectedArray.getInt(i, -1);
            if (index >= 1 && index <= candidateSize) {
                selected.add(index);
            }
        }
        JSONObject descriptionsJson = json.getJSONObject("descriptions");
        Map<Integer, String> descriptions = new LinkedHashMap<>();
        if (descriptionsJson != null) {
            for (Integer index : selected) {
                String description = descriptionsJson.getStr(String.valueOf(index));
                if (StrUtil.isNotBlank(description)) {
                    descriptions.put(index, description);
                }
            }
        }
        return new RerankResult(new ArrayList<>(selected), descriptions);
    }
}