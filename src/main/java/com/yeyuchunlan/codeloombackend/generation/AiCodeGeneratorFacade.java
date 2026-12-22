package com.yeyuchunlan.codeloombackend.generation;

import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.generation.api.AiCodeGeneratorService;
import com.yeyuchunlan.codeloombackend.generation.factory.AiCodeGeneratorServiceFactory;
import com.yeyuchunlan.codeloombackend.generation.session.AppGenerationRegistry;
import com.yeyuchunlan.codeloombackend.generation.message.AiResponseMessage;
import com.yeyuchunlan.codeloombackend.generation.message.FileStreamMessage;
import com.yeyuchunlan.codeloombackend.generation.message.FinalTextMessage;
import com.yeyuchunlan.codeloombackend.generation.message.ThinkingMessage;
import com.yeyuchunlan.codeloombackend.generation.message.ToolExecutedMessage;
import com.yeyuchunlan.codeloombackend.generation.message.ToolRequestMessage;
import com.yeyuchunlan.codeloombackend.generation.message.ToolRoundMessage;
import com.yeyuchunlan.codeloombackend.generation.message.TurnUsageMessage;
import com.yeyuchunlan.codeloombackend.generation.project.AppProjectContext;
import com.yeyuchunlan.codeloombackend.generation.tool.ToolSessionGuard;
import com.yeyuchunlan.codeloombackend.generation.stream.WriteFileArgsStreamDecoder;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.ChatResponseMetadata;
import dev.langchain4j.model.chat.response.StreamingHandle;
import dev.langchain4j.model.output.TokenUsage;
import dev.langchain4j.service.TokenStream;
import dev.langchain4j.service.tool.ToolExecution;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * AI 代码生成外观类：统一入口，组合生成服务调用与流式事件转换。
 */
@Service
@Slf4j
public class AiCodeGeneratorFacade {

    private static final String WRITE_FILE_TOOL = "writeFile";

    @Resource
    private AiCodeGeneratorServiceFactory aiCodeGeneratorServiceFactory;

    @Resource
    private AppGenerationRegistry appGenerationRegistry;

    @Resource
    private ToolSessionGuard toolSessionGuard;

    /**
     * 统一入口：根据类型生成并保存代码（流式，使用 appId）
     *
     * @param userMessage     用户提示词
     * @param codeGenTypeEnum 生成类型
     * @param appId           应用 ID
     * @param turnId          本轮对话标识
     */
    public Flux<String> generateAndSaveCodeStream(String userMessage, CodeGenTypeEnum codeGenTypeEnum,
                                                  Long appId, String turnId) {
        if (codeGenTypeEnum == null) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "生成类型为空");
        }
        AiCodeGeneratorService aiCodeGeneratorService = aiCodeGeneratorServiceFactory.getAiCodeGeneratorService(appId,codeGenTypeEnum);
        String memoryId = AppProjectContext.of(appId, codeGenTypeEnum).memoryId();
        // 付费工具限额按轮重置：跟进修改轮不应被上一轮的备图/查资料计数拦截
        toolSessionGuard.resetRoundCounters(memoryId);
        return switch (codeGenTypeEnum) {
            case HTML -> processTokenStream(aiCodeGeneratorService.generateHtmlCodeStream(memoryId, userMessage), turnId);
            case MULTI_FILE ->
                    processTokenStream(aiCodeGeneratorService.generateMultiFileCodeStream(memoryId, userMessage), turnId);
            case VUE_PROJECT ->
                    processTokenStream(aiCodeGeneratorService.generateVueProjectCodeStream(memoryId, userMessage), turnId);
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
     * @param turnId      本轮对话标识
     * @return Flux<String> 流式响应
     */
    private Flux<String> processTokenStream(TokenStream tokenStream, String turnId) {
        return Flux.create(sink -> {
            // 登记终止器：已取消/陈旧轮直接结束，不发起订阅
            if (!appGenerationRegistry.registerTerminator(turnId, sink::complete)) {
                sink.complete();
                return;
            }
            // 写文件参数增量解码器，按工具调用 ID 隔离；每轮工具响应结束或流终止时清理
            Map<String, WriteFileArgsStreamDecoder> writeDecoders = new ConcurrentHashMap<>();
            AtomicInteger completedModelCalls = new AtomicInteger();
            tokenStream.onPartialResponseWithContext((partialResponse, context) -> {
                        if (!bindHandle(turnId, context.streamingHandle())) {
                            return;
                        }
                        AiResponseMessage aiResponseMessage = new AiResponseMessage(partialResponse.text());
                        sink.next(JSONUtil.toJsonStr(aiResponseMessage));
                    })
                    .onPartialThinkingWithContext((partialThinking, context) -> {
                        if (!bindHandle(turnId, context.streamingHandle())) {
                            return;
                        }
                        ThinkingMessage thinkingMessage = new ThinkingMessage(partialThinking.text());
                        sink.next(JSONUtil.toJsonStr(thinkingMessage));
                    })
                    .onPartialToolCallWithContext((partialToolCall, context) -> {
                        if (!bindHandle(turnId, context.streamingHandle())) {
                            return;
                        }
                        if (!WRITE_FILE_TOOL.equals(partialToolCall.name()) || partialToolCall.id() == null) {
                            return;
                        }
                        String toolCallId = partialToolCall.id();
                        writeDecoders.computeIfAbsent(toolCallId, id -> new WriteFileArgsStreamDecoder(chunk ->
                                        sink.next(JSONUtil.toJsonStr(new FileStreamMessage(id, chunk.path(), chunk.data())))))
                                .accept(partialToolCall.partialArguments());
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
                        writeDecoders.clear();
                        completedModelCalls.incrementAndGet();
                        AiMessage aiMessage = response.aiMessage();
                        if (aiMessage != null && aiMessage.hasToolExecutionRequests()) {
                            sink.next(JSONUtil.toJsonStr(new ToolRoundMessage(aiMessage)));
                        }
                    })
                    .onCompleteResponse((ChatResponse response) -> {
                        writeDecoders.clear();
                        AiMessage aiMessage = response.aiMessage();
                        if (aiMessage != null) {
                            sink.next(JSONUtil.toJsonStr(new FinalTextMessage(aiMessage.text(), aiMessage.thinking())));
                        }
                        if (aiMessage != null && !aiMessage.hasToolExecutionRequests()) {
                            completedModelCalls.incrementAndGet();
                        }
                        ChatResponseMetadata metadata = response.metadata();
                        TokenUsage tokenUsage = metadata == null ? null : metadata.tokenUsage();
                        TurnUsageMessage usageMessage = new TurnUsageMessage(
                                tokenUsage == null ? null : toLong(tokenUsage.inputTokenCount()),
                                tokenUsage == null ? null : toLong(tokenUsage.outputTokenCount()),
                                tokenUsage == null ? null : toLong(tokenUsage.totalTokenCount()),
                                completedModelCalls.get(),
                                metadata == null ? null : metadata.modelName()
                        );
                        sink.next(JSONUtil.toJsonStr(usageMessage));
                        sink.complete();
                    })
                    .onError((Throwable error) -> {
                        writeDecoders.clear();
                        log.error("AI 生成流异常, turnId={}", turnId, error);
                        sink.error(error);
                    })
                    .start();
        });
    }

    private Long toLong(Integer value) {
        return value == null ? null : value.longValue();
    }

    /**
     * 把流句柄绑定到当前轮次；陈旧轮或已取消轮立即取消。
     *
     * @return 是否属于当前可继续的轮次
     */
    private boolean bindHandle(String turnId, StreamingHandle handle) {
        if (appGenerationRegistry.registerHandle(turnId, handle)) {
            return true;
        }
        handle.cancel();
        return false;
    }


}
