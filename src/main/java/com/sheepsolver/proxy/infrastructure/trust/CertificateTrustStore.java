package com.sheepsolver.proxy.infrastructure.trust;

import com.sheepsolver.proxy.domain.enums.TrustState;
import java.nio.file.Path;
import java.security.cert.X509Certificate;

/**
 * 系统证书库接口
 *
 * @author Lunerith
 * @since 1.0.0
 */

public interface CertificateTrustStore {

    /**
     * 检查证书是否受到系统信任
     *
     * @param certificate 待检查证书
     * @return 信任状态
     */
    TrustState inspect(X509Certificate certificate);

    /**
     * 安装证书到系统证书库
     *
     * @param certificatePath 公开证书路径
     */
    void install(Path certificatePath);
}
