package com.yeyuchunlan.codeloombackend.controller;

import cn.hutool.core.util.StrUtil;
import com.mybatisflex.core.paginate.Page;
import com.yeyuchunlan.codeloombackend.annotation.AuthCheck;
import com.yeyuchunlan.codeloombackend.common.BaseResponse;
import com.yeyuchunlan.codeloombackend.common.ResultUtils;
import com.yeyuchunlan.codeloombackend.constant.UserConstant;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.exception.ThrowUtils;
import com.yeyuchunlan.codeloombackend.model.dto.event.ChatEventAppQueryRequest;
import com.yeyuchunlan.codeloombackend.model.dto.event.ChatEventQueryRequest;
import com.yeyuchunlan.codeloombackend.model.dto.event.ChatTurnQueryRequest;
import com.yeyuchunlan.codeloombackend.model.entity.App;
import com.yeyuchunlan.codeloombackend.model.entity.ChatEventLog;
import com.yeyuchunlan.codeloombackend.model.vo.ChatEventAppSummaryVO;
import com.yeyuchunlan.codeloombackend.model.vo.ChatEventSummaryVO;
import com.yeyuchunlan.codeloombackend.model.vo.ChatTurnSummaryVO;
import com.yeyuchunlan.codeloombackend.service.AppService;
import com.yeyuchunlan.codeloombackend.service.ChatEventLogService;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 生成事件管理（只读，仅管理员）：应用 → 轮次 → 事件。
 */
@RestController
@RequestMapping("/chatEvent")
public class ChatEventLogController {

    @Resource
    private ChatEventLogService chatEventLogService;

    @Resource
    private AppService appService;

    /**
     * 应用层：按应用聚合的事件摘要分页。
     *
     * @param chatEventAppQueryRequest 查询请求
     * @return 应用摘要分页
     */
    @PostMapping("/admin/app/list/page/vo")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<Page<ChatEventAppSummaryVO>> listAppSummaryByPage(
            @RequestBody ChatEventAppQueryRequest chatEventAppQueryRequest) {
        ThrowUtils.throwIf(chatEventAppQueryRequest == null, ErrorCode.PARAMS_ERROR);
        long pageNum = chatEventAppQueryRequest.getPageNum();
        long pageSize = chatEventAppQueryRequest.getPageSize();
        ThrowUtils.throwIf(pageNum < 1 || pageSize < 1 || pageSize > 50,
                ErrorCode.PARAMS_ERROR, "分页参数不合法（每页最多 50 条）");
        String keyword = StrUtil.trimToNull(chatEventAppQueryRequest.getKeyword());
        Page<ChatEventAppSummaryVO> page = chatEventLogService.listAppSummaryPage(keyword, pageNum, pageSize);
        fillAppInfo(page.getRecords());
        return ResultUtils.success(page);
    }

    /**
     * 轮次层：按 turnId 聚合的轮次摘要分页。
     *
     * @param chatTurnQueryRequest 查询请求
     * @return 轮次摘要分页
     */
    @PostMapping("/admin/turn/list/page/vo")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<Page<ChatTurnSummaryVO>> listTurnSummaryByPage(
            @RequestBody ChatTurnQueryRequest chatTurnQueryRequest) {
        ThrowUtils.throwIf(chatTurnQueryRequest == null
                        || chatTurnQueryRequest.getAppId() == null
                        || chatTurnQueryRequest.getAppId() <= 0,
                ErrorCode.PARAMS_ERROR, "应用ID无效");
        long pageNum = chatTurnQueryRequest.getPageNum();
        long pageSize = chatTurnQueryRequest.getPageSize();
        ThrowUtils.throwIf(pageNum < 1 || pageSize < 1 || pageSize > 50,
                ErrorCode.PARAMS_ERROR, "分页参数不合法（每页最多 50 条）");
        return ResultUtils.success(chatEventLogService.listTurnSummaryPage(
                chatTurnQueryRequest.getAppId(), pageNum, pageSize));
    }

    /**
     * 事件层：某轮的事件时间线摘要（不含 longtext）。
     *
     * @param chatEventQueryRequest 查询请求
     * @return 事件摘要列表
     */
    @PostMapping("/admin/turn/event/list")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<List<ChatEventSummaryVO>> listTurnEvents(
            @RequestBody ChatEventQueryRequest chatEventQueryRequest) {
        ThrowUtils.throwIf(chatEventQueryRequest == null
                        || chatEventQueryRequest.getAppId() == null
                        || chatEventQueryRequest.getAppId() <= 0,
                ErrorCode.PARAMS_ERROR, "应用ID无效");
        ThrowUtils.throwIf(StrUtil.isBlank(chatEventQueryRequest.getTurnId()),
                ErrorCode.PARAMS_ERROR, "轮次ID不能为空");
        return ResultUtils.success(chatEventLogService.listTurnEvents(
                chatEventQueryRequest.getAppId(), chatEventQueryRequest.getTurnId()));
    }

    /**
     * 获取单条事件完整内容。
     *
     * @param id 事件 id
     * @return 事件完整内容
     */
    @GetMapping("/admin/get")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<ChatEventLog> getEventById(@RequestParam Long id) {
        ThrowUtils.throwIf(id == null || id <= 0, ErrorCode.PARAMS_ERROR, "事件ID无效");
        ChatEventLog event = chatEventLogService.getById(id);
        ThrowUtils.throwIf(event == null, ErrorCode.NOT_FOUND_ERROR, "事件不存在");
        return ResultUtils.success(event);
    }

    /**
     * 补齐应用名称、类型与所有者（统计 SQL 只查事件表）。
     */
    private void fillAppInfo(List<ChatEventAppSummaryVO> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        List<Long> appIds = records.stream().map(ChatEventAppSummaryVO::getAppId).collect(Collectors.toList());
        Map<Long, App> appMap = appService.listByIds(appIds).stream()
                .collect(Collectors.toMap(App::getId, Function.identity(), (left, right) -> left));
        records.forEach(record -> {
            App app = appMap.get(record.getAppId());
            if (app != null) {
                record.setAppName(app.getAppName());
                record.setCodeGenType(app.getCodeGenType());
                record.setUserId(app.getUserId());
            }
        });
    }
}
