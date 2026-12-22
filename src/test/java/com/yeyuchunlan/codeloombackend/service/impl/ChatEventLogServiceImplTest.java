package com.yeyuchunlan.codeloombackend.service.impl;

import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.query.QueryConditionBuilder;
import com.mybatisflex.core.query.QueryWrapper;
import com.mybatisflex.core.update.UpdateChain;
import com.yeyuchunlan.codeloombackend.mapper.ChatEventLogMapper;
import com.yeyuchunlan.codeloombackend.model.entity.ChatEventLog;
import com.yeyuchunlan.codeloombackend.model.vo.ChatEventAppSummaryVO;
import com.yeyuchunlan.codeloombackend.model.vo.ChatEventSummaryVO;
import com.yeyuchunlan.codeloombackend.model.vo.ChatTurnSummaryVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChatEventLogServiceImplTest {

    private ChatEventLogServiceImpl service;
    private ChatEventLogMapper mapper;

    @BeforeEach
    void setUp() {
        service = new ChatEventLogServiceImpl();
        mapper = mock(ChatEventLogMapper.class);
        ReflectionTestUtils.setField(service, "mapper", mapper);
    }

    @Test
    void listForReplayDesc_按条件查询并限制条数范围() {
        List<ChatEventLog> events = List.of(ChatEventLog.builder().id(8L).build());
        when(mapper.selectListByQuery(any(QueryWrapper.class))).thenReturn(events);

        List<ChatEventLog> result = service.listForReplayDesc(10L, 5L, 20L, 100);

        assertThat(result).isSameAs(events);
        ArgumentCaptor<QueryWrapper> captor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(mapper).selectListByQuery(captor.capture());
        String sql = captor.getValue().toSQL();
        assertThat(sql).contains("appId").contains("10")
                .contains("id").contains("5").contains("20");
        assertThat(sql).contains("100");
    }

    @Test
    void listForReplayDesc_条数下限1_上限5000() {
        when(mapper.selectListByQuery(any(QueryWrapper.class))).thenReturn(List.of());

        service.listForReplayDesc(10L, null, null, 0);
        service.listForReplayDesc(10L, null, null, 99999);

        ArgumentCaptor<QueryWrapper> captor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(mapper, org.mockito.Mockito.times(2)).selectListByQuery(captor.capture());
        assertThat(captor.getAllValues().get(0).toSQL()).contains("1");
        assertThat(captor.getAllValues().get(1).toSQL()).contains("5000");
    }

    @Test
    void getLatestSummary_非法appId_返回null且不查库() {
        assertThat(service.getLatestSummary(null)).isNull();
        assertThat(service.getLatestSummary(0L)).isNull();
        verify(mapper, never()).selectOneByQuery(any(QueryWrapper.class));
    }

    @Test
    void getLatestSummary_正常_返回最新摘要事件() {
        ChatEventLog summary = ChatEventLog.builder().id(50L).content("summary").build();
        when(mapper.selectOneByQuery(any(QueryWrapper.class))).thenReturn(summary);

        ChatEventLog result = service.getLatestSummary(10L);

        assertThat(result).isSameAs(summary);
        ArgumentCaptor<QueryWrapper> captor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(mapper).selectOneByQuery(captor.capture());
        String sql = captor.getValue().toSQL();
        assertThat(sql).contains("CONTEXT_SUMMARY").contains("10");
    }

    @Test
    void getLatestEventId_非法appId_返回null() {
        assertThat(service.getLatestEventId(null)).isNull();
        assertThat(service.getLatestEventId(0L)).isNull();
        verify(mapper, never()).selectOneByQuery(any(QueryWrapper.class));
    }

    @Test
    void getLatestEventId_无事件_返回null() {
        when(mapper.selectOneByQuery(any(QueryWrapper.class))).thenReturn(null);

        assertThat(service.getLatestEventId(10L)).isNull();
    }

    @Test
    void getLatestEventId_有事件_返回最大事件id() {
        when(mapper.selectOneByQuery(any(QueryWrapper.class)))
                .thenReturn(ChatEventLog.builder().id(99L).build());

        assertThat(service.getLatestEventId(10L)).isEqualTo(99L);
    }

    @Test
    void deleteByAppId_非法appId_返回false且不更新() {
        assertThat(service.deleteByAppId(null)).isFalse();
        assertThat(service.deleteByAppId(0L)).isFalse();
        verify(mapper, never()).deleteByQuery(any(QueryWrapper.class));
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void deleteByAppId_成功_设置逻辑删除标记并更新() {
        try (MockedStatic<UpdateChain> update = mockStatic(UpdateChain.class)) {
            UpdateChain chain = mock(UpdateChain.class);
            QueryConditionBuilder builder = mock(QueryConditionBuilder.class);
            update.when(() -> UpdateChain.of(ChatEventLog.class)).thenReturn(chain);
            when(chain.set(any(com.mybatisflex.core.util.LambdaGetter.class), any())).thenReturn(chain);
            when(chain.where(any(com.mybatisflex.core.util.LambdaGetter.class))).thenReturn(builder);
            when(builder.eq(10L)).thenReturn(chain);
            when(chain.update()).thenReturn(true);

            boolean result = service.deleteByAppId(10L);

            assertThat(result).isTrue();
            verify(chain).set(any(com.mybatisflex.core.util.LambdaGetter.class), any());
            verify(builder).eq(10L);
            verify(chain).update();
        }
    }

    @Test
    void softDeleteOlderThan_参数非法_返回false() {
        assertThat(service.softDeleteOlderThan(null, 10)).isFalse();
        assertThat(service.softDeleteOlderThan(0L, 10)).isFalse();
        assertThat(service.softDeleteOlderThan(10L, 0)).isFalse();
        verify(mapper, never()).selectOneByQuery(any(QueryWrapper.class));
    }

    @Test
    void softDeleteOlderThan_事件数不足保留条数_返回false且不删除() {
        when(mapper.selectOneByQuery(any(QueryWrapper.class))).thenReturn(null);

        assertThat(service.softDeleteOlderThan(10L, 5)).isFalse();
        verify(mapper, never()).deleteByQuery(any(QueryWrapper.class));
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void softDeleteOlderThan_正常_逻辑删除早于阈值的记录() {
        ChatEventLog threshold = ChatEventLog.builder().id(100L).build();
        when(mapper.selectOneByQuery(any(QueryWrapper.class))).thenReturn(threshold);
        try (MockedStatic<UpdateChain> update = mockStatic(UpdateChain.class)) {
            UpdateChain chain = mock(UpdateChain.class);
            QueryConditionBuilder builder = mock(QueryConditionBuilder.class);
            update.when(() -> UpdateChain.of(ChatEventLog.class)).thenReturn(chain);
            when(chain.set(any(com.mybatisflex.core.util.LambdaGetter.class), any())).thenReturn(chain);
            when(chain.where(any(com.mybatisflex.core.util.LambdaGetter.class))).thenReturn(builder);
            when(builder.eq(10L)).thenReturn(chain);
            when(chain.and(any(com.mybatisflex.core.util.LambdaGetter.class))).thenReturn(builder);
            when(builder.lt(100L)).thenReturn(chain);
            when(chain.update()).thenReturn(true);

            boolean result = service.softDeleteOlderThan(10L, 5);

            assertThat(result).isTrue();
            verify(builder).eq(10L);
            verify(builder).lt(100L);
            verify(chain).update();
            verify(mapper, never()).deleteByQuery(any(QueryWrapper.class));
        }
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void softDeleteOlderThan_存在最新摘要_删除下界调整为摘要id() {
        ChatEventLog threshold = ChatEventLog.builder().id(100L).build();
        ChatEventLog summary = ChatEventLog.builder().id(80L).build();
        when(mapper.selectOneByQuery(any(QueryWrapper.class))).thenReturn(threshold).thenReturn(summary);
        try (MockedStatic<UpdateChain> update = mockStatic(UpdateChain.class)) {
            UpdateChain chain = mock(UpdateChain.class);
            QueryConditionBuilder builder = mock(QueryConditionBuilder.class);
            update.when(() -> UpdateChain.of(ChatEventLog.class)).thenReturn(chain);
            when(chain.set(any(com.mybatisflex.core.util.LambdaGetter.class), any())).thenReturn(chain);
            when(chain.where(any(com.mybatisflex.core.util.LambdaGetter.class))).thenReturn(builder);
            when(builder.eq(10L)).thenReturn(chain);
            when(chain.and(any(com.mybatisflex.core.util.LambdaGetter.class))).thenReturn(builder);
            when(builder.lt(80L)).thenReturn(chain);
            when(chain.update()).thenReturn(true);

            boolean result = service.softDeleteOlderThan(10L, 5);

            assertThat(result).isTrue();
            verify(builder).lt(80L);
            verify(builder, never()).lt(100L);
        }
    }

    @Test
    void listAppSummaryPage_总数为0_返回空页且不查明细() {
        when(mapper.countAppSummary("k")).thenReturn(0L);

        Page<ChatEventAppSummaryVO> page = service.listAppSummaryPage("k", 2, 10);

        assertThat(page.getRecords()).isEmpty();
        assertThat(page.getTotalRow()).isZero();
        assertThat(page.getPageNumber()).isEqualTo(2);
        assertThat(page.getPageSize()).isEqualTo(10);
        verify(mapper, never()).selectAppSummaryPage(anyString(), anyLong(), anyLong());
    }

    @Test
    void listAppSummaryPage_正常_计算偏移量并返回记录() {
        ChatEventAppSummaryVO record = new ChatEventAppSummaryVO();
        record.setAppId(10L);
        when(mapper.countAppSummary("k")).thenReturn(25L);
        when(mapper.selectAppSummaryPage("k", 10L, 10L)).thenReturn(List.of(record));

        Page<ChatEventAppSummaryVO> page = service.listAppSummaryPage("k", 2, 10);

        assertThat(page.getTotalRow()).isEqualTo(25L);
        assertThat(page.getRecords()).containsExactly(record);
        verify(mapper).selectAppSummaryPage("k", 10L, 10L);
    }

    @Test
    void listTurnSummaryPage_总数为0_返回空页且不查明细() {
        when(mapper.countTurns(10L)).thenReturn(0L);

        Page<ChatTurnSummaryVO> page = service.listTurnSummaryPage(10L, 1, 20);

        assertThat(page.getRecords()).isEmpty();
        assertThat(page.getTotalRow()).isZero();
        verify(mapper, never()).selectTurnSummaryPage(anyLong(), anyLong(), anyLong());
        verify(mapper, never()).selectUserPreviews(anyLong(), any());
    }

    @Test
    void listTurnSummaryPage_明细为空_跳过用户预览查询() {
        when(mapper.countTurns(10L)).thenReturn(5L);
        when(mapper.selectTurnSummaryPage(10L, 0L, 20L)).thenReturn(List.of());

        Page<ChatTurnSummaryVO> page = service.listTurnSummaryPage(10L, 1, 20);

        assertThat(page.getRecords()).isEmpty();
        assertThat(page.getTotalRow()).isEqualTo(5L);
        verify(mapper, never()).selectUserPreviews(anyLong(), any());
    }

    @Test
    void listTurnSummaryPage_正常_补齐每轮用户消息预览() {
        ChatTurnSummaryVO turn1 = new ChatTurnSummaryVO();
        turn1.setTurnId("t1");
        ChatTurnSummaryVO turn2 = new ChatTurnSummaryVO();
        turn2.setTurnId("t2");
        ChatTurnSummaryVO preview1 = new ChatTurnSummaryVO();
        preview1.setTurnId("t1");
        preview1.setUserPreview("首条用户消息");
        ChatTurnSummaryVO duplicate = new ChatTurnSummaryVO();
        duplicate.setTurnId("t1");
        duplicate.setUserPreview("重复消息");
        when(mapper.countTurns(10L)).thenReturn(2L);
        when(mapper.selectTurnSummaryPage(10L, 20L, 10L)).thenReturn(List.of(turn1, turn2));
        when(mapper.selectUserPreviews(10L, List.of("t1", "t2")))
                .thenReturn(List.of(preview1, duplicate));

        Page<ChatTurnSummaryVO> page = service.listTurnSummaryPage(10L, 3, 10);

        assertThat(page.getTotalRow()).isEqualTo(2L);
        assertThat(turn1.getUserPreview()).isEqualTo("首条用户消息");
        assertThat(turn2.getUserPreview()).isEmpty();
    }

    @Test
    void listTurnEvents_委托mapper查询() {
        List<ChatEventSummaryVO> events = List.of(new ChatEventSummaryVO());
        when(mapper.selectTurnEvents(10L, "t1")).thenReturn(events);

        List<ChatEventSummaryVO> result = service.listTurnEvents(10L, "t1");

        assertThat(result).isSameAs(events);
        verify(mapper).selectTurnEvents(10L, "t1");
    }
}
