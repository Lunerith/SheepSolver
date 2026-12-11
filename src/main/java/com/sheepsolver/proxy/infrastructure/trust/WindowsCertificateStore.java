package com.sheepsolver.proxy.infrastructure.trust;

import com.sheepsolver.common.domain.exception.BusinessException;
import com.sheepsolver.proxy.domain.enums.TrustState;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Enumeration;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Windows 当前用户证书库适配器
 *
 * @author Lunerith
 * @since 1.0.0
 */

@Component
public class WindowsCertificateStore implements CertificateTrustStore {

    /**
     * 检查证书是否受到 Windows 信任
     *
     * @param certificate 待检查证书
     * @return 信任状态
     */
    public TrustState inspect(X509Certificate certificate) {
        String operatingSystem = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (!operatingSystem.contains("win")) return TrustState.UNSUPPORTED;

        try {
            KeyStore keyStore = KeyStore.getInstance("Windows-ROOT");
            keyStore.load(null, null);
            Enumeration<String> aliases = keyStore.aliases();

            while (aliases.hasMoreElements()) {
                Certificate trustedCertificate = keyStore.getCertificate(aliases.nextElement());
                if (certificate.equals(trustedCertificate)) return TrustState.TRUSTED;
            }
            return TrustState.NOT_TRUSTED;
        } catch (Exception exception) { return TrustState.UNKNOWN; }
    }

    /**
     * 安装证书到 Windows 当前用户的根证书库
     *
     * @param certificatePath 公开证书路径
     */
    public void install(Path certificatePath) {
        if (!Files.isRegularFile(certificatePath)) throw new BusinessException("CERTIFICATE_FILE_MISSING", "公开证书文件不存在：" + certificatePath);

        try {
            Process process = new ProcessBuilder("certutil.exe", "-user", "-addstore", "Root", certificatePath.toAbsolutePath().toString())
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();

            if (!process.waitFor(60, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new BusinessException("CERTIFICATE_INSTALL_TIMEOUT", "安装证书超时，请检查 Windows 是否正在等待确认");
            }

            if (process.exitValue() != 0) { throw new BusinessException("CERTIFICATE_INSTALL_FAILED", "Windows 安装证书失败，退出码：" + process.exitValue()); }
        } catch (BusinessException exception) { throw exception;
        } catch (Exception exception) { throw new BusinessException("CERTIFICATE_INSTALL_FAILED", "调用 Windows 证书安装程序失败", exception); }
    }
}
