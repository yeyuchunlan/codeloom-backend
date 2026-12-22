package com.yeyuchunlan.codeloombackend.task;

import cn.hutool.core.io.FileUtil;
import com.mybatisflex.core.logicdelete.LogicDeleteManager;
import com.mybatisflex.core.query.QueryWrapper;
import com.yeyuchunlan.codeloombackend.constant.AppConstant;
import com.yeyuchunlan.codeloombackend.generation.project.AppProjectContext;
import com.yeyuchunlan.codeloombackend.integration.cos.CosManager;
import com.yeyuchunlan.codeloombackend.mapper.AppMapper;
import com.yeyuchunlan.codeloombackend.mapper.ChatEventLogMapper;
import com.yeyuchunlan.codeloombackend.mapper.ChatHistoryMapper;
import com.yeyuchunlan.codeloombackend.mapper.UserMapper;
import com.yeyuchunlan.codeloombackend.model.entity.App;
import com.yeyuchunlan.codeloombackend.model.entity.ChatEventLog;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DataCleanupTaskTest {

    private static final long APP_OK = 850001L;
    private static final long APP_COS_FAIL = 850002L;
    private static final String DEPLOY_KEY = "deploy850001";

    private DataCleanupTask task;
    private AppMapper appMapper;
    private ChatHistoryMapper chatHistoryMapper;
    private ChatEventLogMapper chatEventLogMapper;
    private UserMapper userMapper;
    private CosManager cosManager;
    private TransactionTemplate transactionTemplate;

    @BeforeEach
    void setUp() {
        task = new DataCleanupTask();
        appMapper = mock(AppMapper.class);
        chatHistoryMapper = mock(ChatHistoryMapper.class);
        chatEventLogMapper = mock(ChatEventLogMapper.class);
        userMapper = mock(UserMapper.class);
        cosManager = mock(CosManager.class);
        transactionTemplate = mock(TransactionTemplate.class);
        ReflectionTestUtils.setField(task, "retentionDays", 30);
        ReflectionTestUtils.setField(task, "appMapper", appMapper);
        ReflectionTestUtils.setField(task, "chatHistoryMapper", chatHistoryMapper);
        ReflectionTestUtils.setField(task, "chatEventLogMapper", chatEventLogMapper);
        ReflectionTestUtils.setField(task, "userMapper", userMapper);
        ReflectionTestUtils.setField(task, "cosManager", cosManager);
        ReflectionTestUtils.setField(task, "transactionTemplate", transactionTemplate);
        doAnswer(invocation -> {
            java.util.function.Consumer<org.springframework.transaction.TransactionStatus> action =
                    invocation.getArgument(0);
            action.accept(null);
            return null;
        }).when(transactionTemplate).executeWithoutResult(any());
    }

    @AfterEach
    void tearDown() {
        FileUtil.del(AppProjectContext.of(APP_OK, CodeGenTypeEnum.HTML).projectRoot().toFile());
        FileUtil.del(AppConstant.CODE_DEPLOY_ROOT_DIR + java.io.File.separator + DEPLOY_KEY);
    }

    private static void stubLogicDelete(MockedStatic<LogicDeleteManager> logic) {
        logic.when(() -> LogicDeleteManager.execWithoutLogicDelete(org.mockito.ArgumentMatchers.<Supplier<Object>>any()))
                .thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(0)).get());
        logic.when(() -> LogicDeleteManager.execWithoutLogicDelete(org.mockito.ArgumentMatchers.<Runnable>any()))
                .thenAnswer(invocation -> {
                    ((Runnable) invocation.getArgument(0)).run();
                    return null;
                });
    }

    @Test
    void cleanup_无候选数据_不删除任何记录() {
        when(appMapper.selectListByQuery(any(QueryWrapper.class))).thenReturn(List.of());
        when(userMapper.selectListByQuery(any(QueryWrapper.class))).thenReturn(List.of());
        try (MockedStatic<LogicDeleteManager> logic = mockStatic(LogicDeleteManager.class)) {
            stubLogicDelete(logic);

            task.cleanup();

            verify(transactionTemplate, never()).executeWithoutResult(any());
            verify(cosManager, never()).deleteByPrefix(any());
            verify(appMapper, never()).deleteById(any());
            verify(userMapper, never()).deleteById(any());
        }
    }

    @Test
    void cleanup_过期逻辑删除事件_物理删除() {
        ChatEventLog event = ChatEventLog.builder().id(1001L).build();
        when(chatEventLogMapper.selectListByQuery(any(QueryWrapper.class))).thenReturn(List.of(event));
        when(chatEventLogMapper.deleteByQuery(any(QueryWrapper.class))).thenReturn(1);
        when(appMapper.selectListByQuery(any(QueryWrapper.class))).thenReturn(List.of());
        when(userMapper.selectListByQuery(any(QueryWrapper.class))).thenReturn(List.of());
        try (MockedStatic<LogicDeleteManager> logic = mockStatic(LogicDeleteManager.class)) {
            stubLogicDelete(logic);

            task.cleanup();

            ArgumentCaptor<QueryWrapper> captor = ArgumentCaptor.forClass(QueryWrapper.class);
            verify(chatEventLogMapper).deleteByQuery(captor.capture());
            String sql = captor.getValue().toSQL();
            assertThat(sql).contains("isDelete").contains("updateTime").contains("1001");
        }
    }

    @Test
    void cleanup_应用清理成功_删除目录COS前缀并物理删除关联数据() throws Exception {
        Path projectRoot = AppProjectContext.of(APP_OK, CodeGenTypeEnum.HTML).projectRoot();
        Files.createDirectories(projectRoot);
        Files.writeString(projectRoot.resolve("index.html"), "x");
        Path deployDir = Path.of(AppConstant.CODE_DEPLOY_ROOT_DIR, DEPLOY_KEY);
        Files.createDirectories(deployDir);
        Files.writeString(deployDir.resolve("index.html"), "x");
        App app = App.builder().id(APP_OK).codeGenType("html").deployKey(DEPLOY_KEY).build();
        when(appMapper.selectListByQuery(any(QueryWrapper.class))).thenReturn(List.of(app));
        when(userMapper.selectListByQuery(any(QueryWrapper.class))).thenReturn(List.of());
        try (MockedStatic<LogicDeleteManager> logic = mockStatic(LogicDeleteManager.class)) {
            stubLogicDelete(logic);

            task.cleanup();

            verify(cosManager).deleteByPrefix("apps/" + APP_OK + "/");
            verify(chatEventLogMapper).deleteByQuery(any(QueryWrapper.class));
            verify(chatHistoryMapper).deleteByQuery(any(QueryWrapper.class));
            verify(appMapper).deleteById(APP_OK);
            assertThat(projectRoot).doesNotExist();
            assertThat(deployDir).doesNotExist();
        }
    }

    @Test
    void cleanup_应用COS清理失败_保留数据库行等待重试() {
        App app = App.builder().id(APP_COS_FAIL).codeGenType(null).deployKey(null).build();
        when(appMapper.selectListByQuery(any(QueryWrapper.class))).thenReturn(List.of(app));
        when(userMapper.selectListByQuery(any(QueryWrapper.class))).thenReturn(List.of());
        doThrow(new RuntimeException("cos fail")).when(cosManager).deleteByPrefix("apps/" + APP_COS_FAIL + "/");
        try (MockedStatic<LogicDeleteManager> logic = mockStatic(LogicDeleteManager.class)) {
            stubLogicDelete(logic);

            task.cleanup();

            verify(cosManager).deleteByPrefix("apps/" + APP_COS_FAIL + "/");
            verify(transactionTemplate, never()).executeWithoutResult(any());
            verify(chatEventLogMapper, never()).deleteByQuery(any(QueryWrapper.class));
            verify(chatHistoryMapper, never()).deleteByQuery(any(QueryWrapper.class));
            verify(appMapper, never()).deleteById(any());
        }
    }

    @Test
    void cleanup_多个应用_单个失败不影响其他应用清理() {
        App ok = App.builder().id(APP_OK).codeGenType(null).deployKey(null).build();
        App fail = App.builder().id(APP_COS_FAIL).codeGenType(null).deployKey(null).build();
        when(appMapper.selectListByQuery(any(QueryWrapper.class))).thenReturn(List.of(ok, fail));
        when(userMapper.selectListByQuery(any(QueryWrapper.class))).thenReturn(List.of());
        doThrow(new RuntimeException("cos fail")).when(cosManager).deleteByPrefix("apps/" + APP_COS_FAIL + "/");
        try (MockedStatic<LogicDeleteManager> logic = mockStatic(LogicDeleteManager.class)) {
            stubLogicDelete(logic);

            task.cleanup();

            verify(appMapper).deleteById(APP_OK);
            verify(appMapper, never()).deleteById(APP_COS_FAIL);
            verify(transactionTemplate, times(1)).executeWithoutResult(any());
        }
    }

    @Test
    void cleanup_用户清理成功_删除COS前缀并物理删除用户() {
        User user = User.builder().id(5L).build();
        when(appMapper.selectListByQuery(any(QueryWrapper.class))).thenReturn(List.of());
        when(userMapper.selectListByQuery(any(QueryWrapper.class))).thenReturn(List.of(user));
        try (MockedStatic<LogicDeleteManager> logic = mockStatic(LogicDeleteManager.class)) {
            stubLogicDelete(logic);

            task.cleanup();

            verify(cosManager).deleteByPrefix("users/5/");
            verify(userMapper).deleteById(5L);
            verify(transactionTemplate, times(1)).executeWithoutResult(any());
        }
    }

    @Test
    void cleanup_用户COS清理失败_保留数据库行() {
        User user = User.builder().id(5L).build();
        when(appMapper.selectListByQuery(any(QueryWrapper.class))).thenReturn(List.of());
        when(userMapper.selectListByQuery(any(QueryWrapper.class))).thenReturn(List.of(user));
        doThrow(new RuntimeException("cos fail")).when(cosManager).deleteByPrefix("users/5/");
        try (MockedStatic<LogicDeleteManager> logic = mockStatic(LogicDeleteManager.class)) {
            stubLogicDelete(logic);

            task.cleanup();

            verify(cosManager).deleteByPrefix("users/5/");
            verify(userMapper, never()).deleteById(any());
            verify(transactionTemplate, never()).executeWithoutResult(any());
        }
    }
}
