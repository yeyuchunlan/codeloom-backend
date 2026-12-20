package com.yeyuchunlan.codeloombackend.generation.api;

import dev.langchain4j.service.SystemMessage;

/**
 * AI 上下文摘要服务。
 */
public interface AiContextSummaryService {

    /**
     * 把较早的对话压缩成结构化摘要
     *
     * @param conversation 已格式化的历史对话文本
     * @return 摘要正文
     */
    @SystemMessage(fromResource = "prompt/context-summary-system-prompt.txt")
    String summarize(String conversation);
}
