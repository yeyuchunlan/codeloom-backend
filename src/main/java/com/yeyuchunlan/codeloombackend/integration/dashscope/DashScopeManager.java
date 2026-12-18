package com.yeyuchunlan.codeloombackend.integration.dashscope;

import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.integration.dashscope.DashScopeConfig;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.exception.ThrowUtils;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 阿里云百炼生图管理器
 * 调用千问图像模型同步接口，生成结果 URL 有效期为 24 小时，需及时转存
 */
@Component
@Slf4j
public class DashScopeManager {

    /**
     * 千问图像同步生成接口（北京地域）
     */
    private static final String GENERATION_URL =
            "https://dashscope.aliyuncs.com/api/v1/services/aigc/multimodal-generation/generation";

    /**
     * 生成请求超时时间（毫秒），同步生图可能需要十几到几十秒
     */
    private static final int GENERATE_TIMEOUT = 120 * 1000;

    /**
     * 输出方形图片，LOGO 场景足够且体积可控
     */
    private static final String IMAGE_SIZE = "1024*1024";

    @Resource
    private DashScopeConfig dashScopeConfig;

    /**
     * 根据文本描述生成图片
     *
     * @param prompt 图片描述
     * @return 生成图片的临时 URL（24 小时内有效）
     */
    public String generateImage(String prompt) {
        JSONObject requestBody = JSONUtil.createObj()
                .set("model", dashScopeConfig.getModel())
                .set("input", JSONUtil.createObj())
                .set("parameters", JSONUtil.createObj()
                        .set("size", IMAGE_SIZE)
                        .set("n", 1)
                        // LOGO 需要构图可控，关闭提示词智能改写避免模型自由发挥
                        .set("prompt_extend", false)
                        .set("watermark", false)
                        .set("negative_prompt", "文字，字母，数字，水印，拼写错误"));
        // hutool 的 JSONArray.add 返回 boolean，不能链式使用
        JSONArray content = JSONUtil.createArray();
        content.add(JSONUtil.createObj().set("text", prompt));
        JSONArray messages = JSONUtil.createArray();
        messages.add(JSONUtil.createObj().set("role", "user").set("content", content));
        requestBody.getJSONObject("input").set("messages", messages);
        String responseBody;
        try (HttpResponse response = HttpRequest.post(GENERATION_URL)
                .header("Authorization", "Bearer " + dashScopeConfig.getApiKey())
                .header("Content-Type", "application/json")
                .body(requestBody.toString())
                .timeout(GENERATE_TIMEOUT)
                .execute()) {
            responseBody = response.body();
        }
        JSONObject result = JSONUtil.parseObj(responseBody);
        if (StrUtil.isNotBlank(result.getStr("code"))) {
            log.warn("DashScope 生成失败, 请求体: {}, 响应: {}", requestBody, responseBody);
        }
        ThrowUtils.throwIf(StrUtil.isNotBlank(result.getStr("code")),
                ErrorCode.OPERATION_ERROR, "图片生成失败: " + result.getStr("message"));
        String imageUrl = result.getJSONObject("output")
                .getJSONArray("choices").getJSONObject(0)
                .getJSONObject("message")
                .getJSONArray("content").getJSONObject(0)
                .getStr("image");
        ThrowUtils.throwIf(StrUtil.isBlank(imageUrl), ErrorCode.OPERATION_ERROR, "图片生成失败: 未返回图片地址");
        log.info("图片生成成功: {}", prompt);
        return imageUrl;
    }
}