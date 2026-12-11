package com.sheepsolver.proxy.infrastructure.constants;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * 证书相关常量
 *
 * @author Lunerith
 * @since 1.0.0
 */

@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class CertificateConstants {

    // 密钥库中的 CA 密钥别名
    public static final String KEY_ALIAS = "sheep-root";

    // CA 根证书主题
    public static final String CA_SUBJECT = "CN=Sheep Solver Local Debug CA";

    // 密钥库类型
    public static final String KEY_STORE_TYPE = "PKCS12";

    // 证书类型
    public static final String CERTIFICATE_TYPE = "X.509";

    // 密钥算法
    public static final String KEY_ALGORITHM = "RSA";

    // 证书签名算法
    public static final String SIGNATURE_ALGORITHM = "SHA256withRSA";

    // RSA 密钥长度
    public static final int RSA_KEY_SIZE = 2048;

    // CA 根证书有效期天数
    public static final long CA_VALIDITY_DAYS = 3650;
}
