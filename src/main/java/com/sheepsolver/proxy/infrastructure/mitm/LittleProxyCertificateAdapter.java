package com.sheepsolver.proxy.infrastructure.mitm;

import com.sheepsolver.proxy.domain.model.CertificateMaterial;
import com.sheepsolver.proxy.infrastructure.constants.CertificateConstants;
import com.sheepsolver.proxy.infrastructure.utils.CertificateHostUtils;
import io.netty.handler.codec.http.HttpRequest;
import lombok.extern.slf4j.Slf4j;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.*;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509ExtensionUtils;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.littleshoot.proxy.MitmManager;

import javax.net.ssl.*;
import java.math.BigInteger;
import java.net.InetAddress;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * LittleProxy HTTPS MITM 证书适配器
 *
 * @author Lunerith
 * @since 1.0.0
 */

@Slf4j
public final class LittleProxyCertificateAdapter implements MitmManager {

    private final X509Certificate caCertificate;
    private final SSLContext upstreamSslContext;
    private final CertificateMaterial caMaterial;
    private static final String LEAF_ALIAS = "leaf";
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * 初始化 MITM 证书适配器
     *
     * @param caMaterial CA 证书材料
     */
    public LittleProxyCertificateAdapter(CertificateMaterial caMaterial) {
        this.caMaterial = caMaterial;
        this.caCertificate = caMaterial.certificate();

        try {
            caCertificate.checkValidity();
            if (caCertificate.getBasicConstraints() < 0) throw new IllegalArgumentException("当前证书不是有效的 CA 证书");

            if (java.security.Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
                java.security.Security.addProvider(new BouncyCastleProvider());
            }

            this.upstreamSslContext = SSLContext.getDefault();
        } catch (Exception exception) { throw new IllegalStateException("初始化 HTTPS MITM 证书适配器失败", exception); }
    }

    /**
     * 创建连接上游服务器的 SSL 引擎
     *
     * @param peerHost 上游主机
     * @param peerPort 上游端口
     * @return SSL 引擎
     */
    @Override
    public SSLEngine serverSslEngine(String peerHost, int peerPort) {
        try {
            SSLEngine engine = upstreamSslContext.createSSLEngine(peerHost, peerPort);
            engine.setUseClientMode(true);

            SSLParameters parameters = engine.getSSLParameters();
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            engine.setSSLParameters(parameters);

            return engine;
        } catch (Exception exception) { throw new IllegalStateException("创建上游 HTTPS SSL 引擎失败：" + peerHost, exception); }
    }

    /**
     * 创建未指定目标地址的上游 SSL 引擎
     *
     * @return SSL 引擎
     */
    @Override
    public SSLEngine serverSslEngine() {
        try {
            SSLEngine engine = upstreamSslContext.createSSLEngine();
            engine.setUseClientMode(true);
            return engine;
        } catch (Exception exception) { throw new IllegalStateException("创建上游 SSL 引擎失败", exception); }
    }

    /**
     * 为客户端创建目标主机 SSL 引擎
     *
     * @param httpRequest       原始 HTTP 请求
     * @param serverSslSession 上游 SSL 会话
     * @return SSL 引擎
     */
    @Override
    public SSLEngine clientSslEngineFor(HttpRequest httpRequest, SSLSession serverSslSession) {
        String host = serverSslSession.getPeerHost();

        try {
            Certificate[] peerCertificates = serverSslSession.getPeerCertificates();
            if (peerCertificates.length == 0 || !(peerCertificates[0] instanceof X509Certificate upstreamCertificate)) {
                throw new IllegalStateException("上游没有提供有效的 X.509 证书");
            }

            KeyPair leafKeyPair = createLeafKeyPair();
            X509Certificate leafCertificate = createLeafCertificate(host, upstreamCertificate, leafKeyPair);
            KeyStore keyStore = KeyStore.getInstance(CertificateConstants.KEY_STORE_TYPE);
            keyStore.load(null, new char[0]);
            keyStore.setKeyEntry(
                    LEAF_ALIAS,
                    leafKeyPair.getPrivate(),
                    new char[0],
                    new Certificate[]{ leafCertificate, caCertificate}
            );

            KeyManagerFactory keyManagerFactory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            keyManagerFactory.init(keyStore, new char[0]);
            SSLContext clientSslContext = SSLContext.getInstance("TLS");
            clientSslContext.init(keyManagerFactory.getKeyManagers(), null, RANDOM);

            SSLEngine engine = clientSslContext.createSSLEngine();
            engine.setUseClientMode(false);

            log.debug("已为 HTTPS 目标签发临时证书：host={}, subject={}", host, upstreamCertificate.getSubjectX500Principal());
            return engine;
        } catch (Exception exception) { throw new IllegalStateException("为 HTTPS 目标创建客户端 SSL 引擎失败：" + host, exception); }
    }

    /**
     * 创建叶子证书密钥对
     *
     * @return 叶子证书密钥对
     */
    private KeyPair createLeafKeyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance(CertificateConstants.KEY_ALGORITHM);
        generator.initialize(CertificateConstants.RSA_KEY_SIZE, RANDOM);
        return generator.generateKeyPair();
    }

    /**
     * 创建目标主机叶子证书
     *
     * @param host                目标主机
     * @param upstreamCertificate 上游证书
     * @return 叶子证书
     */
    private X509Certificate createLeafCertificate(
            String host,
            X509Certificate upstreamCertificate,
            KeyPair leafKeyPair
    ) throws Exception {
        X500Name issuer = new X500Name(caCertificate.getSubjectX500Principal().getName());
        X500Name subject = new X500Name(upstreamCertificate.getSubjectX500Principal().getName());

        Instant now = Instant.now();
        Date notBefore = Date.from(now.minus(1, ChronoUnit.MINUTES));

        Date notAfter = upstreamCertificate.getNotAfter();
        if (caCertificate.getNotAfter().before(notAfter)) notAfter = caCertificate.getNotAfter();

        JcaX509v3CertificateBuilder builder =
                new JcaX509v3CertificateBuilder(
                        issuer,
                        new BigInteger(159, RANDOM).setBit(158),
                        notBefore,
                        notAfter,
                        subject,
                        leafKeyPair.getPublic()
                );

        builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(false));
        builder.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.digitalSignature | KeyUsage.keyEncipherment));
        builder.addExtension(Extension.extendedKeyUsage, false, new ExtendedKeyUsage(KeyPurposeId.id_kp_serverAuth));
        builder.addExtension(Extension.subjectAlternativeName, false, createSubjectAlternativeNames(host, upstreamCertificate));

        JcaX509ExtensionUtils extensionUtils = new JcaX509ExtensionUtils();
        builder.addExtension(Extension.subjectKeyIdentifier, false, extensionUtils.createSubjectKeyIdentifier(leafKeyPair.getPublic()));
        builder.addExtension(Extension.authorityKeyIdentifier, false, extensionUtils.createAuthorityKeyIdentifier(caCertificate));

        ContentSigner signer = new JcaContentSignerBuilder(CertificateConstants.SIGNATURE_ALGORITHM)
                .setProvider(BouncyCastleProvider.PROVIDER_NAME)
                .build(caMaterial.privateKey());

        X509Certificate certificate = new JcaX509CertificateConverter()
                .setProvider(BouncyCastleProvider.PROVIDER_NAME)
                .getCertificate(builder.build(signer));

        certificate.checkValidity();
        certificate.verify(caCertificate.getPublicKey());

        return certificate;
    }

    /**
     * 创建目标主机的主题备用名称
     *
     * @param host                目标主机
     * @param upstreamCertificate 上游证书
     * @return 主题备用名称
     */
    private GeneralNames createSubjectAlternativeNames(String host, X509Certificate upstreamCertificate) throws Exception {
        List<GeneralName> names = new ArrayList<>();
        Collection<List<?>> subjectAlternativeNames = upstreamCertificate.getSubjectAlternativeNames();

        if (subjectAlternativeNames != null) {
            for (List<?> value : subjectAlternativeNames) {
                if (value.size() < 2 || !(value.get(0) instanceof Integer type)) continue;
                Object name = value.get(1);
                if (type == GeneralName.dNSName && name instanceof String dnsName) names.add(new GeneralName(GeneralName.dNSName, dnsName));
                if (type == GeneralName.iPAddress) {
                    if (name instanceof String ipAddress) names.add(new GeneralName(GeneralName.iPAddress, ipAddress));
                    else if (name instanceof byte[] address) { names.add(new GeneralName(GeneralName.iPAddress, InetAddress.getByAddress(address).getHostAddress())); }
                }
            }
        }

        String normalizedHost = CertificateHostUtils.normalizeHost(host);
        int hostType = CertificateHostUtils.isIpAddress(normalizedHost)
                ? GeneralName.iPAddress
                : GeneralName.dNSName;
        boolean hostExists = names.stream().anyMatch(name -> hostType == name.getTagNo() && normalizedHost.equalsIgnoreCase(name.getName().toString()));
        if (!hostExists) names.add(new GeneralName(hostType, normalizedHost));

        return new GeneralNames(names.toArray(GeneralName[]::new));
    }

}
