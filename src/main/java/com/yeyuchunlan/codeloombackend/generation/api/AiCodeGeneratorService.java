package com.yeyuchunlan.codeloombackend.generation.api;

import dev.langchain4j.service.MemoryId;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.TokenStream;
import dev.langchain4j.service.UserMessage;

/**
 * AI 代码生成服务。
 */
public interface AiCodeGeneratorService {

    /**
     * 生成 HTML 代码（流式）
     *
     * @param memoryId    会话标识（codeGenType:appId）
     * @param userMessage 用户消息
     * @return 生成过程的流式响应
     */
    @SystemMessage(fromResource = "prompt/codegen-html-system-prompt.txt")
    TokenStream generateHtmlCodeStream(@MemoryId String memoryId, @UserMessage String userMessage);

    /**
     * 生成多文件代码（流式）
     *
     * @param memoryId    会话标识（codeGenType:appId）
     * @param userMessage 用户消息
     * @return 生成过程的流式响应
     */
    @SystemMessage(fromResource = "prompt/codegen-multi-file-system-prompt.txt")
    TokenStream generateMultiFileCodeStream(@MemoryId String memoryId, @UserMessage String userMessage);

    /**
     * 生成 Vue 项目代码（流式）
     *
     * @param memoryId    会话标识（codeGenType:appId）
     * @param userMessage 用户消息
     * @return 生成过程的流式响应
     */
    @SystemMessage(fromResource = "prompt/codegen-vue-project-system-prompt.txt")
    TokenStream generateVueProjectCodeStream(@MemoryId String memoryId, @UserMessage String userMessage);

}
