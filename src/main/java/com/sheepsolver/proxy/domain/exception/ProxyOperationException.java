package com.sheepsolver.proxy.domain.exception;

import com.sheepsolver.common.domain.exception.BusinessException;
import com.sheepsolver.proxy.domain.model.ProxyStatus;
import lombok.Getter;

/**
 * 代理操作失败与状态快照
 *
 * @author Lunerith
 * @since 1.0.0
 */
@Getter
public class ProxyOperationException extends BusinessException {
    private final ProxyStatus status;

    public ProxyOperationException(String code, String message, Throwable cause, ProxyStatus status) {
        super(code, message, cause);
        this.status = status;
    }
}
