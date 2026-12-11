package com.sheepsolver.proxy.domain.model;

import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import lombok.NonNull;

/**
 * CA 证书材料
 *
 * @param privateKey  CA 私钥
 * @param certificate CA 证书
 *
 * @author Lunerith
 * @since 1.0.0
 */

public record CertificateMaterial(@NonNull PrivateKey privateKey, @NonNull X509Certificate certificate) {}