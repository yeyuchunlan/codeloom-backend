package com.yeyuchunlan.codeloombackend.generation.stream;

import com.yeyuchunlan.codeloombackend.generation.message.ToolRoundMessage;
import com.yeyuchunlan.codeloombackend.model.vo.ChatHistorySegmentVO;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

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

    @Test
    void 展示分段_合并连续文字与思考并保留交替顺序() {
        TurnAccumulator acc = newAccumulator();
        acc.appendSegmentThinking("思");
        acc.appendSegmentThinking("考");
        acc.appendSegmentText(null);
        acc.appendSegmentText("");
        acc.appendSegmentText("甲");
        acc.appendSegmentText("乙");
        acc.appendSegmentThinking("再想");

        assertThat(acc.getDisplaySegments())
                .extracting(ChatHistorySegmentVO::getKind, ChatHistorySegmentVO::getText)
                .containsExactly(
                        tuple("thinking", "思考"),
                        tuple("text", "甲乙"),
                        tuple("thinking", "再想"));
    }

    @Test
    void 展示分段_工具动作按id原位更新不重复() {
        TurnAccumulator acc = newAccumulator();
        acc.appendSegmentText("先说明");
        acc.upsertSegmentAction(ChatHistorySegmentVO.builder()
                .kind("action").id("c1").name("writeFile").action("write")
                .path("a.js").summary("正在写入文件 a.js").state("pending").build());
        acc.appendSegmentText("再说明");
        acc.upsertSegmentAction(ChatHistorySegmentVO.builder()
                .kind("action").id("c1").name("writeFile").action("write")
                .path("a.js").size(3L).summary("写入文件 a.js（3 B）").state("done").build());

        assertThat(acc.getDisplaySegments()).hasSize(3);
        assertThat(acc.getDisplaySegments().get(0).getText()).isEqualTo("先说明");
        ChatHistorySegmentVO action = acc.getDisplaySegments().get(1);
        assertThat(action.getKind()).isEqualTo("action");
        assertThat(action.getState()).isEqualTo("done");
        assertThat(action.getSummary()).isEqualTo("写入文件 a.js（3 B）");
        assertThat(action.getSize()).isEqualTo(3L);
        assertThat(acc.getDisplaySegments().get(2).getText()).isEqualTo("再说明");
    }

    @Test
    void failPendingSegmentActions_仅标记仍未完成的动作() {
        TurnAccumulator acc = newAccumulator();
        acc.upsertSegmentAction(ChatHistorySegmentVO.builder()
                .kind("action").id("c1").summary("写入文件 a.js").state("pending").build());
        acc.upsertSegmentAction(ChatHistorySegmentVO.builder()
                .kind("action").id("c2").summary("读取文件 b.js").state("done").build());
        acc.appendSegmentText("文字");

        acc.failPendingSegmentActions();

        assertThat(acc.getDisplaySegments())
                .extracting(ChatHistorySegmentVO::getState)
                .containsExactly("failed", "done", null);
        assertThat(acc.getDisplaySegments().get(2).getText()).isEqualTo("文字");
    }
}
