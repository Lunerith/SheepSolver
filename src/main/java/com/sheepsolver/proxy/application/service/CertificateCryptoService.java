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
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.StandardOpenOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.*;
import java.security.cert.Certificate;
import java.security.cert.CertificateExpiredException;
import java.security.cert.CertificateFactory;
import java.security.cert.CertificateNotYetValidException;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.Arrays;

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
     * 创建新的 CA 根证书和密钥库
     *
     * @return 创建并验证的 CA 材料
     */
    public synchronized CertificateMaterial create() {
        validateDistinctPaths();
        if (Files.exists(keyStorePath) || Files.exists(certificatePath)) {
            throw new BusinessException("CERTIFICATE_ALREADY_EXISTS", "本地证书文件已经存在，不允许覆盖");
        }

        byte[] keyStoreBytes = null;
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance(CertificateConstants.KEY_ALGORITHM);
            generator.initialize(CertificateConstants.RSA_KEY_SIZE, RANDOM);
            KeyPair keyPair = generator.generateKeyPair();
            X509Certificate certificate = createCaCertificate(keyPair);
            CertificateMaterial expected = new CertificateMaterial(keyPair.getPrivate(), certificate);
            keyStoreBytes = encodeKeyStore(expected);
            createParent(keyStorePath);
            createParent(certificatePath);

            try {
                writeNewFile(keyStorePath, keyStoreBytes);
            } catch (FileAlreadyExistsException exception) {
                throw new BusinessException("CERTIFICATE_KEY_STORE_ALREADY_EXISTS", "证书密钥库已经存在，不允许覆盖", exception);
            } catch (Exception exception) {
                throw writeFailure("CERTIFICATE_KEY_STORE_WRITE_FAILED", "证书密钥库", matchesKeyStore(expected), exception);
            }

            if (!matchesKeyStore(expected)) {
                throw new BusinessException("CERTIFICATE_KEY_STORE_VERIFY_FAILED", "密钥库写入后无法验证，请检查现有文件");
            }

            byte[] encodedCertificate = certificate.getEncoded();
            try {
                writeNewFile(certificatePath, encodedCertificate);
            } catch (FileAlreadyExistsException exception) {
                throw new BusinessException("CERTIFICATE_FILE_ALREADY_EXISTS", "密钥库已创建，但公开证书文件已经存在，不允许覆盖", exception);
            } catch (Exception exception) {
                throw writeFailure("CERTIFICATE_FILE_WRITE_FAILED", "公开证书", matchesCertificate(certificate), exception);
            }

            if (!matchesCertificate(certificate)) {
                throw new BusinessException("CERTIFICATE_FILE_VERIFY_FAILED", "公开证书写入后无法验证，请检查现有文件");
            }
            CertificateMaterial actual = load();
            if (!sameMaterial(expected, actual)) {
                throw new BusinessException("CERTIFICATE_MATERIAL_MISMATCH", "创建后的证书材料与预期不一致");
            }
            log.info("已创建本地 CA 证书：{}", certificatePath);
            return actual;
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BusinessException("CERTIFICATE_CREATE_FAILED", "创建本地 CA 证书失败，请检查现有证书文件", exception);
        } finally {
            if (keyStoreBytes != null) Arrays.fill(keyStoreBytes, (byte) 0);
        }
    }

    /**
     * 从现有密钥库恢复缺失的公开证书
     *
     * @return 验证后的 CA 材料
     */
    public synchronized CertificateMaterial restoreMissingCertificate() {
        validateDistinctPaths();
        if (!Files.isRegularFile(keyStorePath)) {
            throw new BusinessException("CERTIFICATE_KEY_STORE_MISSING", "证书密钥库不存在，无法恢复公开证书");
        }
        if (Files.exists(certificatePath)) {
            throw new BusinessException("CERTIFICATE_FILE_ALREADY_EXISTS", "公开证书文件已经存在，不允许覆盖");
        }
        CertificateMaterial expected = readKeyStoreOnly();
        try {
            createParent(certificatePath);
            byte[] encodedCertificate = expected.certificate().getEncoded();
            try {
                writeNewFile(certificatePath, encodedCertificate);
            } catch (FileAlreadyExistsException exception) {
                throw new BusinessException("CERTIFICATE_FILE_ALREADY_EXISTS", "公开证书文件已经存在，不允许覆盖", exception);
            } catch (Exception exception) {
                throw writeFailure("CERTIFICATE_RESTORE_WRITE_FAILED", "公开证书", matchesCertificate(expected.certificate()), exception);
            }
            if (!matchesCertificate(expected.certificate())) {
                throw new BusinessException("CERTIFICATE_RESTORE_VERIFY_FAILED", "恢复后的公开证书无法验证，请检查现有文件");
            }
            CertificateMaterial actual = load();
            if (!sameMaterial(expected, actual)) {
                throw new BusinessException("CERTIFICATE_MATERIAL_MISMATCH", "恢复后的证书材料与密钥库不一致");
            }
            return actual;
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BusinessException("CERTIFICATE_RESTORE_FAILED", "恢复公开证书失败，请检查现有文件", exception);
        }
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

    /** 校验证书材料路径 */
    private void validateDistinctPaths() {
        if (keyStorePath.equals(certificatePath)) {
            throw new BusinessException("CERTIFICATE_PATH_INVALID", "密钥库路径和公开证书路径不能相同");
        }
    }

    /**
     * 创建目标文件父目录
     *
     * @param path 目标文件路径
     */
    private void createParent(Path path) throws Exception {
        Path parent = path.getParent();
        if (parent == null) throw new BusinessException("CERTIFICATE_PATH_INVALID", "证书文件路径无效：" + path);
        Files.createDirectories(parent);
    }

    /**
     * 将 CA 材料编码成密钥库
     *
     * @param material CA 材料
     * @return 密钥库字节
     */
    private byte[] encodeKeyStore(CertificateMaterial material) throws Exception {
        KeyStore keyStore = KeyStore.getInstance(CertificateConstants.KEY_STORE_TYPE);
        keyStore.load(null, new char[0]);
        keyStore.setKeyEntry(CertificateConstants.KEY_ALIAS, material.privateKey(), new char[0], new Certificate[]{material.certificate()});
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            keyStore.store(output, new char[0]);
            return output.toByteArray();
        }
    }

    /**
     * 以无覆盖方式创建目标文件
     *
     * @param path 目标路径
     * @param content 文件内容
     */
    private void writeNewFile(Path path, byte[] content) throws Exception {
        try (OutputStream output = Files.newOutputStream(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            output.write(content);
        }
    }

    /**
     * 仅读取密钥库中的 CA 材料
     *
     * @return 已验证的 CA 材料
     */
    private CertificateMaterial readKeyStoreOnly() {
        if (!Files.isRegularFile(keyStorePath)) {
            throw new BusinessException("CERTIFICATE_KEY_STORE_MISSING", "证书密钥库不存在：" + keyStorePath);
        }
        try {
            KeyStore keyStore = KeyStore.getInstance(CertificateConstants.KEY_STORE_TYPE);
            try (InputStream input = Files.newInputStream(keyStorePath)) { keyStore.load(input, new char[0]); }
            Certificate certificate = keyStore.getCertificate(CertificateConstants.KEY_ALIAS);
            Key key = keyStore.getKey(CertificateConstants.KEY_ALIAS, new char[0]);
            if (!(certificate instanceof X509Certificate x509Certificate) || !(key instanceof PrivateKey privateKey)) {
                throw new BusinessException("CERTIFICATE_KEY_STORE_INVALID", "证书密钥库中缺少有效的 CA 密钥项");
            }
            validateCaCertificate(x509Certificate);
            return new CertificateMaterial(privateKey, x509Certificate);
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BusinessException("CERTIFICATE_KEY_STORE_INVALID", "读取证书密钥库失败", exception);
        }
    }

    /**
     * 检查当前密钥库与预期材料是否一致
     *
     * @param expected 预期材料
     * @return 当前可读取内容是否一致
     */
    private boolean matchesKeyStore(CertificateMaterial expected) {
        try { return sameMaterial(expected, readKeyStoreOnly()); }
        catch (RuntimeException exception) { return false; }
    }

    /**
     * 检查当前公开证书与预期是否一致
     *
     * @param expected 预期证书
     * @return 当前可读取内容是否一致
     */
    private boolean matchesCertificate(X509Certificate expected) {
        try { return Files.isRegularFile(certificatePath) && expected.equals(readCertificate()); }
        catch (RuntimeException exception) { return false; }
    }

    /**
     * 对比两份 CA 证书和私钥
     *
     * @param expected 预期材料
     * @param actual 实际材料
     * @return 是否一致
     */
    private boolean sameMaterial(CertificateMaterial expected, CertificateMaterial actual) {
        byte[] expectedKey = expected.privateKey().getEncoded();
        byte[] actualKey = actual.privateKey().getEncoded();
        try {
            return expected.certificate().equals(actual.certificate()) && expectedKey != null && actualKey != null
                    && MessageDigest.isEqual(expectedKey, actualKey);
        } finally {
            if (expectedKey != null) Arrays.fill(expectedKey, (byte) 0);
            if (actualKey != null) Arrays.fill(actualKey, (byte) 0);
        }
    }

    /**
     * 保留文件写入或关闭失败的原始原因
     *
     * @param code 错误编码
     * @param name 文件说明
     * @param matches 当前是否可以读取到一致内容
     * @param cause 原始异常
     * @return 包含诊断信息的业务异常
     */
    private BusinessException writeFailure(String code, String name, boolean matches, Exception cause) {
        String observation = matches
                ? "当前读取的内容与预期一致，但写入结果仍需处理"
                : "当前文件缺失、不可读或与预期不一致";
        return new BusinessException(code, name + "写入失败，" + observation, cause);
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
