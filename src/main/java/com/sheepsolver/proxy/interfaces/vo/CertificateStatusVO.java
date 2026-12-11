package com.sheepsolver.proxy.interfaces.vo;

import com.sheepsolver.proxy.domain.enums.CertificateState;
import com.sheepsolver.proxy.domain.enums.TrustState;

/**
 * 证书状态响应
 *
 * @param certificateState 本地证书材料状态
 * @param trustState       操作系统对证书的信任状态
 *
 * @author Lunerith
 * @since 1.0.0
 */

public record CertificateStatusVO(CertificateState certificateState,  TrustState trustState) {

    /** 判断证书是否可以使用 */
    public boolean ready() {
        return certificateState == CertificateState.COMPLETE
                && trustState == TrustState.TRUSTED;
    }

    /** 判断是否需要创建证书 */
    public boolean needsCreation() {
        return certificateState == CertificateState.ABSENT;
    }

    /** 判断是否需要安装证书 */
    public boolean needsInstallation() {
        return certificateState == CertificateState.COMPLETE
                && trustState == TrustState.NOT_TRUSTED;
    }
}
