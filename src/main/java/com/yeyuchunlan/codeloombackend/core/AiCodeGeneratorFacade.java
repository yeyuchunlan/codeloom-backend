package com.yeyuchunlan.codeloombackend.core;

import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.ai.AiCodeGeneratorService;
import com.yeyuchunlan.codeloombackend.ai.AiCodeGeneratorServiceFactory;
import com.yeyuchunlan.codeloombackend.ai.model.message.AiResponseMessage;
import com.yeyuchunlan.codeloombackend.ai.model.message.FinalTextMessage;
import com.yeyuchunlan.codeloombackend.ai.model.message.ThinkingMessage;
import com.yeyuchunlan.codeloombackend.ai.model.message.ToolExecutedMessage;
import com.yeyuchunlan.codeloombackend.ai.model.message.ToolRequestMessage;
import com.yeyuchunlan.codeloombackend.ai.model.message.ToolRoundMessage;
import com.yeyuchunlan.codeloombackend.ai.tools.AppProjectContext;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.service.TokenStream;
import dev.langchain4j.service.tool.ToolExecution;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

/**
 * AI 代码生成外观类，统一组合生成、工具调用和保存功能
 */
@Service
public class AiCodeGeneratorFacade {



    @Resource
    private AiCodeGeneratorServiceFactory aiCodeGeneratorServiceFactory;


    /**
     * 统一入口：根据类型生成并保存代码（流式，使用 appId）
     *
     * @param userMessage     用户提示词
     * @param codeGenTypeEnum 生成类型
     * @param appId           应用 ID
     */
    public Flux<String> generateAndSaveCodeStream(String userMessage, CodeGenTypeEnum codeGenTypeEnum, Long appId) {
        if (codeGenTypeEnum == null) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "生成类型为空");
        }
        // 根据 appId 获取对应的 AI 服务实例
        AiCodeGeneratorService aiCodeGeneratorService = aiCodeGeneratorServiceFactory.getAiCodeGeneratorService(appId,codeGenTypeEnum);
        String memoryId = AppProjectContext.of(appId, codeGenTypeEnum).memoryId();
        return switch (codeGenTypeEnum) {
            case HTML -> processTokenStream(aiCodeGeneratorService.generateHtmlCodeStream(memoryId, userMessage));
            case MULTI_FILE ->
                    processTokenStream(aiCodeGeneratorService.generateMultiFileCodeStream(memoryId, userMessage));
            case VUE_PROJECT ->
                    processTokenStream(aiCodeGeneratorService.generateVueProjectCodeStream(memoryId, userMessage));
            default -> {
                String errorMessage = "不支持的生成类型：" + codeGenTypeEnum.getValue();
                throw new BusinessException(ErrorCode.SYSTEM_ERROR, errorMessage);
            }
        };
    }

    /**
     * 将 TokenStream 转换为 Flux<String>，并传递工具调用信息
     *
     * @param tokenStream TokenStream 对象
     * @return Flux<String> 流式响应
     */
    private Flux<String> processTokenStream(TokenStream tokenStream) {
        return Flux.create(sink -> {
            tokenStream.onPartialResponse((String partialResponse) -> {
                        AiResponseMessage aiResponseMessage = new AiResponseMessage(partialResponse);
                        sink.next(JSONUtil.toJsonStr(aiResponseMessage));
                    })
                    .onPartialThinking((partialThinking) -> {
                        ThinkingMessage thinkingMessage = new ThinkingMessage(partialThinking.text());
                        sink.next(JSONUtil.toJsonStr(thinkingMessage));
                    })
                    .beforeToolExecution((beforeToolExecution) -> {
                        ToolRequestMessage toolRequestMessage = new ToolRequestMessage(beforeToolExecution.request());
                        sink.next(JSONUtil.toJsonStr(toolRequestMessage));
                    })
                    .onToolExecuted((ToolExecution toolExecution) -> {
                        ToolExecutedMessage toolExecutedMessage = new ToolExecutedMessage(toolExecution);
                        sink.next(JSONUtil.toJsonStr(toolExecutedMessage));
                    })
                    .onIntermediateResponse((ChatResponse response) -> {
                        AiMessage aiMessage = response.aiMessage();
                        if (aiMessage != null && aiMessage.hasToolExecutionRequests()) {
                            sink.next(JSONUtil.toJsonStr(new ToolRoundMessage(aiMessage)));
                        }
                    })
                    .onCompleteResponse((ChatResponse response) -> {
                        AiMessage aiMessage = response.aiMessage();
                        if (aiMessage != null) {
                            sink.next(JSONUtil.toJsonStr(new FinalTextMessage(aiMessage.text(), aiMessage.thinking())));
                        }
                        sink.complete();
                    })
                    .onError((Throwable error) -> {
                        error.printStackTrace();
                        sink.error(error);
                    })
                    .start();
        });
    }


}