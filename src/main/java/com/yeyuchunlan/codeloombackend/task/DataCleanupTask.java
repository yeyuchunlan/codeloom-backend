package com.yeyuchunlan.codeloombackend.task;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;
import com.mybatisflex.core.logicdelete.LogicDeleteManager;
import com.mybatisflex.core.query.QueryWrapper;
import com.yeyuchunlan.codeloombackend.generation.project.AppProjectContext;
import com.yeyuchunlan.codeloombackend.constant.AppConstant;
import com.yeyuchunlan.codeloombackend.integration.cos.CosManager;
import com.yeyuchunlan.codeloombackend.mapper.AppMapper;
import com.yeyuchunlan.codeloombackend.mapper.ChatEventLogMapper;
import com.yeyuchunlan.codeloombackend.mapper.ChatHistoryMapper;
import com.yeyuchunlan.codeloombackend.mapper.UserMapper;
import com.yeyuchunlan.codeloombackend.model.entity.App;
import com.yeyuchunlan.codeloombackend.model.entity.ChatEventLog;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.File;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 软删除数据的到期清理任务：应用文件、COS 对象、数据库行。
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "codeloom.cleanup", name = "enabled", havingValue = "true", matchIfMissing = true)
public class DataCleanupTask {

    private static final int EVENT_PURGE_BATCH_SIZE = 500;

    @Value("${codeloom.cleanup.retention-days:30}")
    private int retentionDays;

    @Resource
    private AppMapper appMapper;

    @Resource
    private ChatHistoryMapper chatHistoryMapper;

    @Resource
    private ChatEventLogMapper chatEventLogMapper;

    @Resource
    private UserMapper userMapper;

    @Resource
    private CosManager cosManager;

    @Resource
    private TransactionTemplate transactionTemplate;

    /**
     * 清理超过保留期的软删除应用与用户数据。
     * 文件或 COS 清理失败时保留数据库行等待下次重试；成功后在事务内物理删除数据库记录。
     */
    @Scheduled(cron = "${codeloom.cleanup.cron:0 0 3 * * ?}")
    public void cleanup() {
        LocalDateTime cutoff = LocalDateTime.now().minusDays(retentionDays);
        cleanupEvents(cutoff);
        cleanupApps(cutoff);
        cleanupUsers(cutoff);
    }

    private void cleanupEvents(LocalDateTime cutoff) {
        int totalDeleted = 0;
        while (true) {
            List<ChatEventLog> events = LogicDeleteManager.execWithoutLogicDelete(() ->
                    chatEventLogMapper.selectListByQuery(QueryWrapper.create()
                            .select("id")
                            .eq(ChatEventLog::getIsDelete, 1)
                            .lt(ChatEventLog::getUpdateTime, cutoff)
                            .orderBy(ChatEventLog::getId, true)
                            .limit(0, EVENT_PURGE_BATCH_SIZE)));
            if (events == null || events.isEmpty()) {
                break;
            }
            List<Long> ids = events.stream().map(ChatEventLog::getId).toList();
            int deleted = LogicDeleteManager.execWithoutLogicDelete(() ->
                    chatEventLogMapper.deleteByQuery(QueryWrapper.create()
                            .in(ChatEventLog::getId, ids)
                            .eq(ChatEventLog::getIsDelete, 1)
                            .lt(ChatEventLog::getUpdateTime, cutoff)));
            totalDeleted += deleted;
            if (deleted == 0 || events.size() < EVENT_PURGE_BATCH_SIZE) {
                break;
            }
        }
        if (totalDeleted > 0) {
            log.info("过期事件清理完成: purged={}", totalDeleted);
        }
    }

    private void cleanupApps(LocalDateTime cutoff) {
        List<App> apps = LogicDeleteManager.execWithoutLogicDelete(() ->
                appMapper.selectListByQuery(QueryWrapper.create()
                        .eq("isDelete", 1)
                        .lt("updateTime", cutoff)));
        int purged = 0;
        int failed = 0;
        for (App app : apps) {
            try {
                if (!cleanupAppFiles(app)) {
                    failed++;
                    log.warn("应用文件清理失败，保留数据库行等待重试: appId={}", app.getId());
                    continue;
                }
                transactionTemplate.executeWithoutResult(status ->
                        LogicDeleteManager.execWithoutLogicDelete(() -> {
                            chatEventLogMapper.deleteByQuery(QueryWrapper.create().eq("appId", app.getId()));
                            chatHistoryMapper.deleteByQuery(QueryWrapper.create().eq("appId", app.getId()));
                            appMapper.deleteById(app.getId());
                        }));
                purged++;
            } catch (Exception e) {
                failed++;
                log.error("应用清理失败: appId={}", app.getId(), e);
            }
        }
        log.info("应用到期清理完成: candidates={}, purged={}, failed={}", apps.size(), purged, failed);
    }

    private boolean cleanupAppFiles(App app) {
        boolean ok = true;
        CodeGenTypeEnum codeGenType = CodeGenTypeEnum.getEnumByValue(app.getCodeGenType());
        if (codeGenType != null) {
            ok = deleteDirectory(AppProjectContext.of(app.getId(), codeGenType).projectRoot().toString());
        }
        if (StrUtil.isNotBlank(app.getDeployKey())) {
            ok = deleteDirectory(AppConstant.CODE_DEPLOY_ROOT_DIR + File.separator + app.getDeployKey()) && ok;
        }
        if (ok) {
            try {
                cosManager.deleteByPrefix("apps/" + app.getId() + "/");
            } catch (Exception e) {
                log.error("应用 COS 清理失败: appId={}", app.getId(), e);
                ok = false;
            }
        }
        return ok;
    }

    private void cleanupUsers(LocalDateTime cutoff) {
        List<User> users = LogicDeleteManager.execWithoutLogicDelete(() ->
                userMapper.selectListByQuery(QueryWrapper.create()
                        .eq("isDelete", 1)
                        .lt("updateTime", cutoff)));
        int purged = 0;
        int failed = 0;
        for (User user : users) {
            try {
                cosManager.deleteByPrefix("users/" + user.getId() + "/");
                transactionTemplate.executeWithoutResult(status ->
                        LogicDeleteManager.execWithoutLogicDelete(() -> userMapper.deleteById(user.getId())));
                purged++;
            } catch (Exception e) {
                failed++;
                log.error("用户清理失败: userId={}", user.getId(), e);
            }
        }
        log.info("用户到期清理完成: candidates={}, purged={}, failed={}", users.size(), purged, failed);
    }

    private boolean deleteDirectory(String path) {
        File dir = new File(path);
        if (!dir.exists()) {
            return true;
        }
        try {
            return FileUtil.del(dir);
        } catch (Exception e) {
            log.error("目录删除失败: {}", path, e);
            return false;
        }
    }
}
