package com.yeyuchunlan.codeloombackend.common;

import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PageRequestTest {

    private static final Set<String> ALLOWED = Set.of("id", "createTime");

    @Test
    void checkAdminPage_页大小越界_抛参数异常() {
        PageRequest zero = new PageRequest();
        zero.setPageSize(0);
        assertThatThrownBy(() -> zero.checkAdminPage(ALLOWED))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("每页最多 50 条")
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());

        PageRequest tooLarge = new PageRequest();
        tooLarge.setPageSize(51);
        assertThatThrownBy(() -> tooLarge.checkAdminPage(ALLOWED))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());

        PageRequest badPageNum = new PageRequest();
        badPageNum.setPageNum(0);
        assertThatThrownBy(() -> badPageNum.checkAdminPage(ALLOWED))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
    }

    @Test
    void checkAdminPage_非法排序字段_抛参数异常() {
        PageRequest request = new PageRequest();
        request.setSortField("message");

        assertThatThrownBy(() -> request.checkAdminPage(ALLOWED))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不支持的排序字段")
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
    }

    @Test
    void checkAdminPage_白名单与空值_放行() {
        PageRequest blankSort = new PageRequest();
        blankSort.setPageSize(50);
        blankSort.checkAdminPage(ALLOWED);

        PageRequest allowedSort = new PageRequest();
        allowedSort.setSortField("createTime");
        allowedSort.setPageSize(1);
        allowedSort.checkAdminPage(ALLOWED);
    }
}
