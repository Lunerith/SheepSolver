package com.sheepsolver.proxy.interfaces.vo;

import java.time.Instant;

/**
 * 证书公开信息
 *
 * @param fingerprintSha256 证书 SHA-256 指纹
 * @param subject               证书主体
 * @param issuer                证书签发者
 * @param serialNumber          证书序列号
 * @param notBefore             证书生效时间
 * @param notAfter              证书失效时间
 * @param signatureAlgorithm    签名算法
 * @param publicKeyAlgorithm    公钥算法
 * @param publicKeySize         公钥长度
 * @param caCertificate         是否为 CA 证书
 *
 * @author Lunerith
 * @since 1.0.0
 */

public record CertificateInfoVO(
        String fingerprintSha256,
        String subject,
        String issuer,
        String serialNumber,
        Instant notBefore,
        Instant notAfter,
        String signatureAlgorithm,
        String publicKeyAlgorithm,
        int publicKeySize,
        boolean caCertificate
) {
}