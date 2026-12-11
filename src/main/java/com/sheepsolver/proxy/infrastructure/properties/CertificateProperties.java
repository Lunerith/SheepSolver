package com.sheepsolver.proxy.infrastructure.properties;

import java.nio.file.Path;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 证书文件配置
 *
 * @author Lunerith
 * @since 1.0.0
 */

@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "sheep.proxy.certificate")
public class CertificateProperties {

    // PKCS12 密钥库路径
    private Path keyStorePath = Path.of(
            System.getProperty("user.home"),
            ".sheepsolver",
            "proxy-ca.p12"
    );

    // 公开证书路径
    private Path certificatePath = Path.of(
            System.getProperty("user.home"),
            ".sheepsolver",
            "proxy-ca.cer"
    );
}