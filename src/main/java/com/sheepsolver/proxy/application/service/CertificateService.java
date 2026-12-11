package com.sheepsolver.proxy.application.service;

import com.sheepsolver.common.domain.exception.BusinessException;
import com.sheepsolver.proxy.domain.enums.CertificateState;
import com.sheepsolver.proxy.domain.enums.TrustState;
import com.sheepsolver.proxy.domain.model.CertificateMaterial;
import com.sheepsolver.proxy.infrastructure.properties.CertificateProperties;
import com.sheepsolver.proxy.infrastructure.trust.CertificateTrustStore;
import com.sheepsolver.proxy.interfaces.assembler.CertificateInfoAssembler;
import com.sheepsolver.proxy.interfaces.vo.CertificateInfoVO;
import com.sheepsolver.proxy.interfaces.vo.CertificateStatusVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.X509Certificate;

/**
 * 证书业务服务
 *
 * @author Lunerith
 * @since 1.0.0
 */

@Slf4j
@Service
@RequiredArgsConstructor
public class CertificateService {

    private final CertificateProperties properties;
    private final CertificateCryptoService cryptoService;
    private final CertificateTrustStore certificateStore;
    private final CertificateInfoAssembler certificateInfoAssembler;

    /**
     * 检查当前证书状态
     *
     * @return 证书状态
     */
    public CertificateStatusVO inspect() {
        Path keyStorePath = properties.getKeyStorePath();
        Path certificatePath = properties.getCertificatePath();

        boolean hasKeyStore = Files.isRegularFile(keyStorePath);
        boolean hasCertificate = Files.isRegularFile(certificatePath);

        if (!hasKeyStore && !hasCertificate) return new CertificateStatusVO(CertificateState.ABSENT, TrustState.UNKNOWN);
        if (!hasKeyStore || !hasCertificate) return new CertificateStatusVO(CertificateState.INCOMPLETE, TrustState.UNKNOWN);

        try {
            X509Certificate certificate = cryptoService.readCertificate();
            cryptoService.load();
            TrustState trustState = certificateStore.inspect(certificate);

            return new CertificateStatusVO(CertificateState.COMPLETE, trustState);
        } catch (BusinessException exception) {
            log.warn("证书状态检查失败：{}", exception.getMessage());

            CertificateState state = "CERTIFICATE_EXPIRED".equals(exception.getCode())
                    ? CertificateState.EXPIRED
                    : CertificateState.CORRUPTED;

            return new CertificateStatusVO(state, TrustState.UNKNOWN);
        }
    }

    /**
     * 创建本地 CA 证书
     *
     * @return 证书公开信息
     */
    public CertificateInfoVO create() {
        CertificateMaterial material = cryptoService.create();
        return certificateInfoAssembler.toVO(material.certificate());
    }

    /**
     * 从已有密钥库恢复缺失的公开证书
     *
     * @return 恢复后的证书公开信息
     */
    public CertificateInfoVO restoreMissingCertificate() {
        CertificateMaterial material = cryptoService.restoreMissingCertificate();
        return certificateInfoAssembler.toVO(material.certificate());
    }

    /**
     * 安装证书到 Windows 当前用户的受信任根证书库
     */
    public void install() {
        CertificateStatusVO status = inspect();
        if (status.certificateState() != CertificateState.COMPLETE) {
            throw new BusinessException("CERTIFICATE_NOT_READY", "当前证书材料不可用，无法安装");
        }

        X509Certificate certificate = cryptoService.readCertificate();
        if (status.trustState() == TrustState.TRUSTED) return;
        certificateStore.install(cryptoService.getCertificatePath());

        if (certificateStore.inspect(certificate) != TrustState.TRUSTED) {
            throw new BusinessException("CERTIFICATE_INSTALL_FAILED", "证书安装后仍未获得 Windows 信任");
        }

        log.info("证书已安装到 Windows 当前用户的受信任根证书库");
    }

    /**
     * 验证证书是否可以启动代理
     */
    public void verifyReady() {
        CertificateStatusVO status = inspect();
        if (!status.ready()) throw new BusinessException("CERTIFICATE_NOT_READY", "证书尚未准备完成，当前状态为：" + status.certificateState().getDescription());
    }

    /**
     * 读取证书公开信息
     *
     * @return 证书公开信息
     */
    public CertificateInfoVO readInfo() { return certificateInfoAssembler.toVO(cryptoService.readCertificate()); }
}
