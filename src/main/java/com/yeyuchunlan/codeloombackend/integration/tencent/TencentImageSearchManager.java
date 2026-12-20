package com.yeyuchunlan.codeloombackend.integration.tencent;

import cn.hutool.crypto.digest.DigestUtil;
import cn.hutool.crypto.digest.HMac;
import cn.hutool.crypto.digest.HmacAlgorithm;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.integration.tencent.TencentImageSearchConfig;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.exception.ThrowUtils;
import com.yeyuchunlan.codeloombackend.model.image.ImageCandidate;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 腾讯云联网图像搜索（文搜图）管理器
 * 官方文档：https://cloud.tencent.com/document/product/1815/127087
 * 计费接口（60 元/千次）：中文查询直接作为主源，非中文查询仅在 Pixabay 无结果时兜底
 * 返回的原图 URL 带签名会过期且可能防盗链，调用方必须立即下载转存。
 */
@Component
@Slf4j
public class TencentImageSearchManager {

    private static final String HOST = "wimgs.tencentcloudapi.com";
    private static final String ENDPOINT = "https://" + HOST;
    private static final String SERVICE = "wimgs";
    private static final String ACTION = "SearchByText";
    private static final String VERSION = "2025-11-06";
    private static final String ALGORITHM = "TC3-HMAC-SHA256";
    private static final String CONTENT_TYPE = "application/json; charset=utf-8";
    private static final int SEARCH_TIMEOUT = 8 * 1000;
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC);

    @Resource
    private TencentImageSearchConfig tencentImageSearchConfig;

    /**
     * 按关键词搜索全网图片（接口无数量参数，返回固定一批，清洗由编排层负责）
     *
     * @param query 搜索关键词（支持中文）
     * @return 候选列表（原图 + 缩略图 + 宽高）
     */
    public List<ImageCandidate> searchByText(String query) {
        String body = JSONUtil.createObj().set("Query", query).toString();
        long timestamp = Instant.now().getEpochSecond();
        String authorization = buildAuthorization(body, timestamp);
        String responseBody;
        try (HttpResponse response = HttpRequest.post(ENDPOINT)
                .header("Authorization", authorization)
                .header("Content-Type", CONTENT_TYPE)
                .header("Host", HOST)
                .header("X-TC-Action", ACTION)
                .header("X-TC-Version", VERSION)
                .header("X-TC-Timestamp", String.valueOf(timestamp))
                .body(body)
                .timeout(SEARCH_TIMEOUT)
                .execute()) {
            responseBody = response.body();
        }
        JSONObject result = JSONUtil.parseObj(responseBody).getJSONObject("Response");
        ThrowUtils.throwIf(result == null, ErrorCode.OPERATION_ERROR, "腾讯搜图响应格式异常");
        JSONObject error = result.getJSONObject("Error");
        if (error != null) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR,
                    "腾讯搜图失败: " + error.getStr("Code") + " " + error.getStr("Message"));
        }
        JSONArray images = result.getJSONArray("Images");
        List<ImageCandidate> candidates = new ArrayList<>();
        if (images == null) {
            return candidates;
        }
        for (int i = 0; i < images.size(); i++) {
            // Images 元素是 JSON 字符串而非对象，需二次解析
            JSONObject item = JSONUtil.parseObj(images.getStr(i));
            candidates.add(new ImageCandidate(
                    item.getStr("title"),
                    item.getStr("origPicUrl"),
                    item.getStr("thumbnailUrl"),
                    item.getInt("origPicWidth", 0),
                    item.getInt("origPicHeight", 0),
                    "tencent"));
        }
        log.info("腾讯搜图返回 {} 条候选: query={}", candidates.size(), query);
        return candidates;
    }

    /**
     * TC3-HMAC-SHA256 签名（腾讯云 API v3 标准流程，无官方 wimgs SDK 故手写）
     */
    private String buildAuthorization(String body, long timestamp) {
        String date = DATE_FORMAT.format(Instant.ofEpochSecond(timestamp));
        String canonicalHeaders = "content-type:" + CONTENT_TYPE + "\nhost:" + HOST
                + "\nx-tc-action:" + ACTION.toLowerCase() + "\n";
        String signedHeaders = "content-type;host;x-tc-action";
        String canonicalRequest = "POST\n/\n\n" + canonicalHeaders + "\n" + signedHeaders
                + "\n" + DigestUtil.sha256Hex(body);
        String credentialScope = date + "/" + SERVICE + "/tc3_request";
        String stringToSign = ALGORITHM + "\n" + timestamp + "\n" + credentialScope
                + "\n" + DigestUtil.sha256Hex(canonicalRequest);
        byte[] secretDate = hmac(("TC3" + tencentImageSearchConfig.getSecretKey()).getBytes(StandardCharsets.UTF_8), date);
        byte[] secretService = hmac(secretDate, SERVICE);
        byte[] secretSigning = hmac(secretService, "tc3_request");
        String signature = cn.hutool.core.util.HexUtil.encodeHexStr(hmac(secretSigning, stringToSign));
        return ALGORITHM + " Credential=" + tencentImageSearchConfig.getSecretId() + "/" + credentialScope
                + ", SignedHeaders=" + signedHeaders + ", Signature=" + signature;
    }

    private byte[] hmac(byte[] key, String data) {
        return new HMac(HmacAlgorithm.HmacSHA256, key).digest(data);
    }
}