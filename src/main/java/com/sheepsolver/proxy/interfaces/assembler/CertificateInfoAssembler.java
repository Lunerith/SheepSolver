package com.sheepsolver.proxy.interfaces.assembler;

import com.sheepsolver.common.domain.exception.BusinessException;
import com.sheepsolver.proxy.interfaces.vo.CertificateInfoVO;
import java.security.MessageDigest;
import java.security.cert.CertificateEncodingException;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.stereotype.Component;

/**
 * 证书公开信息转换器
 *
 * @author Lunerith
 * @since 1.0.0
 */

@Component
public class CertificateInfoAssembler {

    /**
     * 转换证书公开信息
     *
     * @param certificate X.509 证书
     * @return 证书公开信息
     */
    public CertificateInfoVO toVO(X509Certificate certificate) {
        try {
            byte[] encoded = certificate.getEncoded();
            String fingerprint = HexFormat.ofDelimiter(":").withUpperCase().formatHex(MessageDigest.getInstance("SHA-256").digest(encoded));
            int publicKeySize = certificate.getPublicKey() instanceof RSAPublicKey rsaPublicKey ? rsaPublicKey.getModulus().bitLength() : certificate.getPublicKey().getEncoded().length * 8;

            return new CertificateInfoVO(
                    fingerprint,
                    certificate.getSubjectX500Principal().getName(),
                    certificate.getIssuerX500Principal().getName(),
                    certificate.getSerialNumber().toString(16),
                    certificate.getNotBefore().toInstant(),
                    certificate.getNotAfter().toInstant(),
                    certificate.getSigAlgName(),
                    certificate.getPublicKey().getAlgorithm(),
                    publicKeySize,
                    certificate.getBasicConstraints() >= 0
            );
        } catch (CertificateEncodingException | NoSuchAlgorithmException exception) {
            throw new BusinessException("CERTIFICATE_INFO_READ_FAILED", "读取证书公开信息失败", exception);
        }
    }
}