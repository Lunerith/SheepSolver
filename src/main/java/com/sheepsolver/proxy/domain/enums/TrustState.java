package com.sheepsolver.proxy.domain.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 操作系统对证书的信任状态
 *
 * @author Lunerith
 * @since 1.0.0
 */

@Getter
@RequiredArgsConstructor
public enum TrustState {

    TRUSTED("Windows 已信任证书"),                  // Windows 已信任证书
    NOT_TRUSTED("证书存在但 Windows 尚未信任"),      // 证书存在但 Windows 尚未信任
    UNKNOWN("暂时无法判断信任状态"),                  // 暂时无法判断信任状态
    UNSUPPORTED("当前环境不支持检查系统证书库");       // 当前环境不支持检查系统证书库

    private final String description;
}
