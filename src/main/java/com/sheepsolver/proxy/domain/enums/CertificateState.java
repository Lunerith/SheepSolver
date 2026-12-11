package com.sheepsolver.proxy.domain.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 本地证书材料状态
 *
 * @author Lunerith
 * @since 1.0.0
 */

@Getter
@RequiredArgsConstructor
public enum CertificateState {

    ABSENT("密钥库和证书文件都不存在"),         // 密钥库和证书文件都不存在
    INCOMPLETE("密钥库或证书文件缺失"),        // 密钥库或证书文件缺失
    COMPLETE("密钥库和证书文件完整且内容匹配"),  // 密钥库和证书文件完整且内容匹配
    CORRUPTED("文件损坏或证书内容不匹配"),      // 文件损坏或证书内容不匹配
    EXPIRED("证书已过期");                   // 证书已过期

    private final String description;
}
