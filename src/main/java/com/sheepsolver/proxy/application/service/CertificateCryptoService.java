package com.sheepsolver.proxy.application.service;

import com.sheepsolver.common.domain.exception.BusinessException;
import com.sheepsolver.proxy.domain.model.CertificateMaterial;
import com.sheepsolver.proxy.infrastructure.constants.CertificateConstants;
import com.sheepsolver.proxy.infrastructure.properties.CertificateProperties;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.*;
import java.security.cert.Certificate;
import java.security.cert.CertificateExpiredException;
import java.security.cert.CertificateFactory;
import java.security.cert.CertificateNotYetValidException;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;

/**
 * 证书加密和密钥库服务
 *
 * @author Lunerith
 * @since 1.0.0
 */

@Slf4j
@Service
public class CertificateCryptoService {

    @Getter
    private final Path certificatePath;
    private final Path keyStorePath;
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * 初始化证书加密和密钥库服务
     *
     * @param properties 证书文件配置
     */
    public CertificateCryptoService(CertificateProperties properties) {
        this.keyStorePath = properties.getKeyStorePath().toAbsolutePath().normalize();
        this.certificatePath = properties.getCertificatePath().toAbsolutePath().normalize();
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) Security.addProvider(new BouncyCastleProvider());
    }

    /**
     * 创建新的 CA 根证书
     *
     * @return CA 证书材料
     */
    public CertificateMaterial create() {
        // 证书校验
        if (Files.exists(keyStorePath) || Files.exists(certificatePath)) {
            throw new BusinessException("CERTIFICATE_ALREADY_EXISTS", "本地证书文件已经存在，不允许覆盖");
        }

        // 创建证书
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance(CertificateConstants.KEY_ALGORITHM);
            generator.initialize(CertificateConstants.RSA_KEY_SIZE, RANDOM);

            KeyPair keyPair = generator.generateKeyPair();
            X509Certificate certificate = createCaCertificate(keyPair);

            writeKeyStore(keyPair.getPrivate(), certificate);
            writeCertificate(certificate);

            log.info("已创建本地 CA 证书：{}", certificatePath);

            return new CertificateMaterial(keyPair.getPrivate(), certificate);
        }
        catch (BusinessException exception) { throw exception; }
        catch (Exception exception) { throw new BusinessException("CERTIFICATE_CREATE_FAILED", "创建本地 CA 证书失败", exception); }
    }

    /**
     * 读取已有的 CA 证书
     *
     * @return CA 证书材料
     */
    public CertificateMaterial load() {
        if (!Files.isRegularFile(keyStorePath)) throw new BusinessException("CERTIFICATE_KEY_STORE_MISSING", "证书密钥库不存在：" + keyStorePath);

        try {
            KeyStore keyStore = KeyStore.getInstance(CertificateConstants.KEY_STORE_TYPE);
            try (InputStream input = Files.newInputStream(keyStorePath)) { keyStore.load(input, new char[0]); }
            Certificate certificate = keyStore.getCertificate(CertificateConstants.KEY_ALIAS);
            Key key = keyStore.getKey(CertificateConstants.KEY_ALIAS, new char[0]);

            if (!(certificate instanceof X509Certificate x509Certificate) || !(key instanceof PrivateKey privateKey)) {
                throw new BusinessException("CERTIFICATE_KEY_STORE_INVALID", "证书密钥库中缺少有效的 CA 密钥项");
            }

            validateCaCertificate(x509Certificate);
            if (Files.isRegularFile(certificatePath)) {
                X509Certificate exportedCertificate = readCertificate();
                if (!x509Certificate.equals(exportedCertificate)) throw new BusinessException("CERTIFICATE_FILE_MISMATCH", "密钥库证书与导出证书不一致");
            }

            return new CertificateMaterial(privateKey, x509Certificate);
        } catch (BusinessException exception) { throw exception;
        } catch (Exception exception) { throw new BusinessException("CERTIFICATE_KEY_STORE_INVALID", "读取证书密钥库失败", exception); }
    }

    /**
     * 读取导出的公开证书
     *
     * @return 公开证书
     */
    public X509Certificate readCertificate() {
        if (!Files.isRegularFile(certificatePath)) throw new BusinessException("CERTIFICATE_FILE_MISSING", "证书文件不存在：" + certificatePath);

        try (InputStream input = Files.newInputStream(certificatePath)) {
            Certificate certificate = CertificateFactory.getInstance(CertificateConstants.CERTIFICATE_TYPE).generateCertificate(input);
            if (!(certificate instanceof X509Certificate x509Certificate)) throw new BusinessException("CERTIFICATE_FILE_INVALID", "证书文件不是有效的 X.509 证书");

            validateCaCertificate(x509Certificate);
            return x509Certificate;
        } catch (BusinessException exception) { throw exception;
        } catch (Exception exception) { throw new BusinessException("CERTIFICATE_FILE_INVALID", "读取公开证书失败", exception); }
    }

    /**
     * 创建自签名 CA 根证书
     *
     * @param keyPair CA 密钥对
     * @return CA 根证书
     */
    private X509Certificate createCaCertificate(KeyPair keyPair) throws Exception {Instant now = Instant.now();
        X500Name subject = new X500Name(CertificateConstants.CA_SUBJECT);
        JcaX509v3CertificateBuilder builder =
                new JcaX509v3CertificateBuilder(
                        subject,
                        new BigInteger(159, RANDOM).setBit(158),
                        Date.from(now.minus(1, ChronoUnit.MINUTES)),
                        Date.from(now.plus(CertificateConstants.CA_VALIDITY_DAYS, ChronoUnit.DAYS)),
                        subject,
                        keyPair.getPublic()
                );

        builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(0));
        builder.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.keyCertSign | KeyUsage.cRLSign));
        ContentSigner signer = new JcaContentSignerBuilder(CertificateConstants.SIGNATURE_ALGORITHM)
                .setProvider(BouncyCastleProvider.PROVIDER_NAME)
                .build(keyPair.getPrivate());

        X509Certificate certificate = new JcaX509CertificateConverter()
                .setProvider(BouncyCastleProvider.PROVIDER_NAME)
                .getCertificate(builder.build(signer));

        certificate.checkValidity();
        certificate.verify(certificate.getPublicKey());

        return certificate;
    }

    /**
     * 写入 PKCS12 密钥库
     *
     * @param privateKey  CA 私钥
     * @param certificate CA 证书
     */
    private void writeKeyStore(PrivateKey privateKey, X509Certificate certificate) throws Exception {
        Path parent = keyStorePath.getParent();
        if (parent == null) throw new BusinessException("CERTIFICATE_PATH_INVALID", "证书密钥库路径无效：" + keyStorePath);
        Files.createDirectories(parent);
        Path temporaryPath = Files.createTempFile(parent, "sheep-ca-keystore-", ".tmp");

        try {
            KeyStore keyStore = KeyStore.getInstance(CertificateConstants.KEY_STORE_TYPE);
            keyStore.load(null, new char[0]);
            keyStore.setKeyEntry(CertificateConstants.KEY_ALIAS, privateKey, new char[0], new Certificate[]{certificate});

            try (OutputStream output = Files.newOutputStream(temporaryPath)) { keyStore.store(output, new char[0]); }
            try { Files.move(temporaryPath, keyStorePath, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException exception) { Files.move(temporaryPath, keyStorePath); }
        } finally { Files.deleteIfExists(temporaryPath); }
    }


    /**
     * 写入公开证书文件
     *
     * @param certificate CA 证书
     */
    private void writeCertificate(X509Certificate certificate) throws Exception {
        // 校验证书并创建公开证书目录
        Path parent = certificatePath.getParent();
        if (parent == null) throw new BusinessException("CERTIFICATE_PATH_INVALID", "公开证书路径无效：" + certificatePath);
        Files.createDirectories(parent);
        Path temporaryPath = Files.createTempFile(parent, "sheep-ca-certificate-", ".tmp");

        // 写入证书
        try {
            Files.write(temporaryPath, certificate.getEncoded());
            try { Files.move(temporaryPath, certificatePath, StandardCopyOption.ATOMIC_MOVE);}
            catch (AtomicMoveNotSupportedException exception) { Files.move(temporaryPath, certificatePath); }
        } finally { Files.deleteIfExists(temporaryPath); }
    }

    /**
     * 验证 CA 证书
     *
     * @param certificate 待验证证书
     */
    private void validateCaCertificate(X509Certificate certificate) throws Exception {
        try { certificate.checkValidity(); }
        catch (CertificateExpiredException exception) { throw new BusinessException("CERTIFICATE_EXPIRED", "证书已过期", exception); }
        catch (CertificateNotYetValidException exception) { throw new BusinessException("CERTIFICATE_NOT_YET_VALID", "证书尚未生效", exception); }

        certificate.verify(certificate.getPublicKey());
        if (certificate.getBasicConstraints() < 0) throw new BusinessException("CERTIFICATE_NOT_CA", "当前证书不是有效的 CA 证书");
    }
}
