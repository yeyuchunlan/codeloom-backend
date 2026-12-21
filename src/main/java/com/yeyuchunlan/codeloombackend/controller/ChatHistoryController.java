package com.yeyuchunlan.codeloombackend.controller;

import com.mybatisflex.core.paginate.Page;
import com.yeyuchunlan.codeloombackend.annotation.AuthCheck;
import com.yeyuchunlan.codeloombackend.common.BaseResponse;
import com.yeyuchunlan.codeloombackend.common.ResultUtils;
import com.yeyuchunlan.codeloombackend.constant.UserConstant;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.exception.ThrowUtils;
import com.yeyuchunlan.codeloombackend.model.dto.chathistory.ChatHistoryQueryRequest;
import com.yeyuchunlan.codeloombackend.model.entity.ChatHistory;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.vo.ChatHistoryAdminVO;
import com.yeyuchunlan.codeloombackend.model.vo.ChatHistoryVO;
import com.yeyuchunlan.codeloombackend.model.vo.MyTurnVO;
import com.yeyuchunlan.codeloombackend.service.ChatHistoryService;
import com.yeyuchunlan.codeloombackend.service.UserService;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.Set;

/**
 * 对话历史接口。
 *
 * @author yeyuchunlan
 */
@RestController
@RequestMapping("/chatHistory")
public class ChatHistoryController {

    private static final Set<String> ADMIN_CHAT_SORT_FIELDS = Set.of("id", "createTime");

    @Resource
    private ChatHistoryService chatHistoryService;
    @Resource
    private UserService userService;

    /**
     * 分页查询某个应用的对话历史（游标查询）
     *
     * @param appId          应用ID
     * @param pageSize       页面大小
     * @param lastCreateTime 最后一条记录的创建时间
     * @param request        请求
     * @return 对话历史分页
     */
    @GetMapping("/app/{appId}")
    public BaseResponse<Page<ChatHistoryVO>> listAppChatHistory(@PathVariable Long appId,
                                                              @RequestParam(defaultValue = "10") int pageSize,
                                                              @RequestParam(required = false) LocalDateTime lastCreateTime,
                                                              HttpServletRequest request) {
        User loginUser = userService.getLoginUser(request);
        Page<ChatHistory> result = chatHistoryService.listAppChatHistoryByPage(appId, pageSize, lastCreateTime, loginUser);
        return ResultUtils.success(toChatHistoryVOPage(result));
    }

    /**
     * 管理员分页查询所有对话历史（仅返回预览与名称）
     *
     * @param chatHistoryQueryRequest 查询请求
     * @return 对话历史管理端分页
     */
    @PostMapping("/admin/list/page/vo")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<Page<ChatHistoryAdminVO>> listAllChatHistoryByPageForAdmin(@RequestBody ChatHistoryQueryRequest chatHistoryQueryRequest) {
        ThrowUtils.throwIf(chatHistoryQueryRequest == null, ErrorCode.PARAMS_ERROR);
        chatHistoryQueryRequest.checkAdminPage(ADMIN_CHAT_SORT_FIELDS);
        return ResultUtils.success(chatHistoryService.listAdminChatHistoryPage(chatHistoryQueryRequest));
    }

    /**
     * 管理员获取单条对话历史全文
     *
     * @param id 对话消息 ID
     * @return 完整对话历史
     */
    @GetMapping("/admin/get")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<ChatHistoryVO> getChatHistoryById(@RequestParam Long id) {
        ThrowUtils.throwIf(id == null || id <= 0, ErrorCode.PARAMS_ERROR, "消息ID无效");
        return ResultUtils.success(chatHistoryService.getAdminChatHistory(id));
    }

    /**
     * 获取当前用户的生成历史（跨应用 user 消息，游标分页）
     *
     * @param pageSize       页面大小
     * @param lastCreateTime 游标：最后一条记录的创建时间
     * @param request        请求
     * @return 生成历史分页
     */
    @GetMapping("/my/turns/page")
    public BaseResponse<Page<MyTurnVO>> listMyTurns(@RequestParam(defaultValue = "10") int pageSize,
                                                    @RequestParam(required = false) LocalDateTime lastCreateTime,
                                                    HttpServletRequest request) {
        User loginUser = userService.getLoginUser(request);
        return ResultUtils.success(chatHistoryService.listMyTurns(loginUser, pageSize, lastCreateTime));
    }

    /**
     * 将对话历史实体分页转换为视图对象分页。
     */
    private Page<ChatHistoryVO> toChatHistoryVOPage(Page<ChatHistory> page) {
        Page<ChatHistoryVO> voPage = new Page<>(page.getPageNumber(), page.getPageSize(), page.getTotalRow());
        voPage.setRecords(chatHistoryService.getChatHistoryVOList(page.getRecords()));
        return voPage;
    }

}
