package com.yeyuchunlan.codeloombackend.generation.tool;

import com.yeyuchunlan.codeloombackend.generation.project.AppProjectContext;

import cn.hutool.json.JSONObject;
import com.yeyuchunlan.codeloombackend.integration.dashscope.DashScopeManager;
import com.yeyuchunlan.codeloombackend.integration.image.ImageAssetManager;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolMemoryId;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * LOGO 生成工具
 * 调用百炼千问图像模型生成网站 LOGO，下载转存后返回可用的图片 URL
 */
@Slf4j
@Component
public class LogoGenerateTool extends BaseTool {

    /**
     * 每个网站会话最多生成一次的终止提示
     */
    private static final String STOP_MESSAGE = "LOGO 生成工具已停止：每个网站最多生成一次。"
            + "请使用 HTML 文字品牌标识或纯 CSS 图形继续完成页面。";

    /**
     * 生成失败的终止提示（避免模型重试造成重复扣费）
     */
    private static final String FAIL_MESSAGE = "LOGO 生成失败，本次不得再次调用图像生成工具。"
            + "请使用 HTML 文字品牌标识或纯 CSS 图形继续完成页面。";

    @Resource
    private DashScopeManager dashScopeManager;

    @Resource
    private ImageAssetManager imageAssetManager;

    @Resource
    private ToolSessionGuard toolSessionGuard;

    @Tool("生成网站 LOGO 图片，返回可直接使用的图片 URL。这是付费工具，每个网站最多调用一次，只在需要品牌标识时使用")
    public String generateLogo(
            @P("LOGO 设计描述，说明行业、品牌名寓意和主色调，例如：一家精品咖啡店的徽标，暖棕色系，以咖啡豆为元素")
            String prompt,
            @ToolMemoryId String memoryId
    ) {
        if (toolSessionGuard.recordCall(memoryId, getToolName()) > 1) {
            log.warn("LOGO 生成达到每站一次上限: {}", memoryId);
            return STOP_MESSAGE;
        }
        // 白底、简洁与"图内禁文字"约束由服务端固定追加：生图模型写中文易出错，LOGO 文字应由旁侧 HTML 排版承担
        String fullPrompt = prompt + "，网站 LOGO 设计，纯白背景，居中构图，简洁现代，画面干净，图片中禁止包含任何文字、字母和数字";
        try {
            String tempImageUrl = dashScopeManager.generateImage(fullPrompt);
            long appId = AppProjectContext.fromMemoryId(memoryId).appId();
            String cosUrl = imageAssetManager.fetchAndUpload(tempImageUrl, appId, "logos");
            log.info("LOGO 生成并转存成功: {}", cosUrl);
            return cosUrl;
        } catch (Exception e) {
            log.error("LOGO 生成失败: {}", prompt, e);
            return FAIL_MESSAGE;
        }
    }

    @Override
    public String getToolName() {
        return "generateLogo";
    }

    @Override
    public String getDisplayName() {
        return "生成LOGO";
    }

    @Override
    public String generateToolExecutedResult(JSONObject arguments) {
        return String.format("""
                        [工具调用] %s
                        描述：%s
                        """,
                getDisplayName(), arguments.getStr("prompt"));
    }
}