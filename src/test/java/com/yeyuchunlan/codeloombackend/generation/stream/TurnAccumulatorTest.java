package com.yeyuchunlan.codeloombackend.generation.stream;

import com.yeyuchunlan.codeloombackend.generation.message.ToolRoundMessage;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TurnAccumulatorTest {

    private TurnAccumulator newAccumulator() {
        return new TurnAccumulator(1L, 2L, "turn-1", "html", "用户消息");
    }

    @Test
    void 构造函数_保存基础字段() {
        TurnAccumulator acc = newAccumulator();

        assertThat(acc.getAppId()).isEqualTo(1L);
        assertThat(acc.getUserId()).isEqualTo(2L);
        assertThat(acc.getTurnId()).isEqualTo("turn-1");
        assertThat(acc.getCodeGenType()).isEqualTo("html");
        assertThat(acc.getUserMessage()).isEqualTo("用户消息");
    }

    @Test
    void appendDisplay_忽略null与空串_拼接其余片段() {
        TurnAccumulator acc = newAccumulator();
        acc.appendDisplay("a");
        acc.appendDisplay(null);
        acc.appendDisplay("");
        acc.appendDisplay("b");

        assertThat(acc.getDisplay()).isEqualTo("ab");
    }

    @Test
    void appendModelText_独立于展示文本() {
        TurnAccumulator acc = newAccumulator();
        acc.appendDisplay("展示");
        acc.appendModelText("模型");
        acc.appendModelText(null);
        acc.appendModelText("");

        assertThat(acc.getModelText()).isEqualTo("模型");
        assertThat(acc.getDisplay()).isEqualTo("展示");
    }

    @Test
    void appendThinking_拼接深度思考() {
        TurnAccumulator acc = newAccumulator();
        acc.appendThinking("t1");
        acc.appendThinking(null);
        acc.appendThinking("");
        acc.appendThinking("t2");

        assertThat(acc.getThinking()).isEqualTo("t1t2");
    }

    @Test
    void markCancelled_仅第一次返回true() {
        TurnAccumulator acc = newAccumulator();

        assertThat(acc.markCancelled()).isTrue();
        assertThat(acc.markCancelled()).isFalse();
        assertThat(acc.getCancelled().get()).isTrue();
    }

    @Test
    void addRound_轮次号递增_空工具调用转为空列表() {
        TurnAccumulator acc = newAccumulator();

        acc.addRound("text1", List.of(new ToolRoundMessage.ToolCallItem("id1", "readFile", "{}")), "think1");
        acc.addRound("text2", null, null);

        assertThat(acc.getRoundNo()).isEqualTo(2);
        assertThat(acc.getRounds()).hasSize(2);
        assertThat(acc.getRounds().get(0).getRoundNo()).isEqualTo(1);
        assertThat(acc.getRounds().get(0).getText()).isEqualTo("text1");
        assertThat(acc.getRounds().get(0).getThinking()).isEqualTo("think1");
        assertThat(acc.getRounds().get(0).getToolCalls()).hasSize(1);
        assertThat(acc.getRounds().get(1).getRoundNo()).isEqualTo(2);
        assertThat(acc.getRounds().get(1).getToolCalls()).isEmpty();
    }

    @Test
    void addResult_归属当前轮次() {
        TurnAccumulator acc = newAccumulator();
        acc.addRound("t1", List.of(), null);
        acc.addResult("id1", "readFile", "r1");
        acc.addRound("t2", List.of(), null);
        acc.addResult("id2", "readFile", "r2");

        assertThat(acc.getResults()).hasSize(2);
        assertThat(acc.getResults().get(0).getRoundNo()).isEqualTo(1);
        assertThat(acc.getResults().get(0).getToolCallId()).isEqualTo("id1");
        assertThat(acc.getResults().get(0).getToolName()).isEqualTo("readFile");
        assertThat(acc.getResults().get(0).getResult()).isEqualTo("r1");
        assertThat(acc.getResults().get(1).getRoundNo()).isEqualTo(2);
        assertThat(acc.getResults().get(1).getToolCallId()).isEqualTo("id2");
    }

    @Test
    void 最终文本与思考_可设置() {
        TurnAccumulator acc = newAccumulator();
        acc.setFinalText("final");
        acc.setFinalThinking("final-think");

        assertThat(acc.getFinalText()).isEqualTo("final");
        assertThat(acc.getFinalThinking()).isEqualTo("final-think");
    }
}
