package com.sheepsolver.common.domain.exception;

import lombok.Getter;

/**
 * 业务异常
 *
 * @author Lunerith
 * @since 1.0.0
 */

@Getter
public class BusinessException extends RuntimeException {

    private final String code;

    /**
     * 创建业务异常
     *
     * @param code    异常编码
     * @param message 异常信息
     */
    public BusinessException(String code, String message) {
        super(message);
        this.code = code;
    }

    /**
     * 创建带原始原因的业务异常
     *
     * @param code    异常编码
     * @param message 异常信息
     * @param cause   原始异常
     */
    public BusinessException(String code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

}
