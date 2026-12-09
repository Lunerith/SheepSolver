package com.sheepsolver;

import java.math.BigInteger;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;

import io.netty.handler.codec.http.HttpRequest;
import lombok.extern.slf4j.Slf4j;
import org.bouncycastle.asn1.ASN1Encodable;
import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.ASN1OctetString;
import org.bouncycastle.asn1.ASN1Primitive;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509ExtensionUtils;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.littleshoot.proxy.MitmManager;

/** 使用持久化根证书，为每个 HTTPS 目标签发短期站点证书的 MITM 管理器。 */
@Slf4j
public final class SheepMitmManager implements MitmManager {

    private static final char[] EMPTY_PASSWORD = new char[0];
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Set<String> REBUILT_EXTENSIONS = Set.of(
            Extension.authorityKeyIdentifier.getId(),
            Extension.subjectKeyIdentifier.getId(),
            Extension.subjectAlternativeName.getId(),
            Extension.authorityInfoAccess.getId(),
            Extension.cRLDistributionPoints.getId(),
            "1.3.6.1.4.1.11129.2.4.2"); // Signed Certificate Timestamp list

    private final KeyPair caKeyPair;
    private final X509Certificate caCertificate;
    private final SSLContext upstreamSslContext;

    public SheepMitmManager(Path caKeyStorePath, Path exportedCaCertificate, char[] password) {
        try {
            Files.createDirectories(caKeyStorePath.toAbsolutePath().getParent());
            KeyStore caKeyStore = KeyStore.getInstance("PKCS12");
            if (Files.exists(caKeyStorePath)) {
                try (InputStream input = Files.newInputStream(caKeyStorePath)) {
                    caKeyStore.load(input, password);
                }
                this.caCertificate = (X509Certificate) caKeyStore.getCertificate("sheep-root");
                PrivateKey privateKey = (PrivateKey) caKeyStore.getKey("sheep-root", password);
                if (caCertificate == null || privateKey == null) {
                    throw new IllegalStateException("CA 密钥库中缺少 sheep-root 密钥项");
                }
                caCertificate.checkValidity();
                caCertificate.verify(caCertificate.getPublicKey());
                this.caKeyPair = new KeyPair(caCertificate.getPublicKey(), privateKey);
                log.info("复用持久化 MITM 根证书：{}", caKeyStorePath.toAbsolutePath());
            } else {
                this.caKeyPair = generateRsaKeyPair();
                this.caCertificate = createCaCertificate(caKeyPair);
                caKeyStore.load(null, password);
                caKeyStore.setKeyEntry("sheep-root", caKeyPair.getPrivate(), password,
                        new Certificate[]{caCertificate});
                try (OutputStream output = Files.newOutputStream(caKeyStorePath)) {
                    caKeyStore.store(output, password);
                }
                log.info("已创建持久化 MITM 根证书：{}", caKeyStorePath.toAbsolutePath());
            }
            this.upstreamSslContext = SSLContext.getDefault();
            Files.write(exportedCaCertificate, caCertificate.getEncoded());
            log.info("根证书公钥文件：{}", exportedCaCertificate.toAbsolutePath());
        } catch (Exception e) {
            if (e instanceof java.io.IOException && e.getCause() instanceof java.security.UnrecoverableKeyException) {
                throw new IllegalStateException("证书密码错误，请重新输入", e);
            }
            throw new IllegalStateException(
                    "初始化 HTTPS MITM 证书失败；请检查输入的密钥库密码，以及 CA 密钥库是否可读", e);
        }
    }

    @Override
    public SSLEngine serverSslEngine(String peerHost, int peerPort) {
        if (isGameHost(peerHost)) {
            log.info("游戏上游 TLS 目标：{}:{}", peerHost, peerPort);
        }
        SSLEngine engine = upstreamSslContext.createSSLEngine(peerHost, peerPort);
        engine.setUseClientMode(true);
        SSLParameters parameters = engine.getSSLParameters();
        parameters.setEndpointIdentificationAlgorithm("HTTPS");
        engine.setSSLParameters(parameters);
        return engine;
    }

    @Override
    public SSLEngine serverSslEngine() {
        SSLEngine engine = upstreamSslContext.createSSLEngine();
        engine.setUseClientMode(true);
        return engine;
    }

    @Override
    public SSLEngine clientSslEngineFor(HttpRequest httpRequest, SSLSession serverSslSession) {
        String host = serverSslSession.getPeerHost();
        try {
            Certificate[] peerCertificates = serverSslSession.getPeerCertificates();
            if (peerCertificates.length == 0 || !(peerCertificates[0] instanceof X509Certificate upstreamCertificate)) {
                throw new IllegalStateException("上游没有提供 X.509 站点证书");
            }
            if (isGameHost(host)) {
                log.info("为游戏客户端签发站点证书：host={}, upstreamSubject={}, issuer={}",
                        host, upstreamCertificate.getSubjectX500Principal(),
                        upstreamCertificate.getIssuerX500Principal());
            }
            SSLContext leafContext = createLeafSslContext(host, upstreamCertificate);
            SSLEngine engine = leafContext.createSSLEngine();
            engine.setUseClientMode(false);
            return engine;
        } catch (Exception e) {
            throw new IllegalStateException("为 HTTPS 目标签发证书失败：" + host, e);
        }
    }

    /** sheepscope 的微信兼容方案要求：叶子证书复用 CA 公钥/私钥，并克隆真实上游证书。 */
    private SSLContext createLeafSslContext(String host, X509Certificate upstreamCertificate) throws Exception {
        X509Certificate leafCertificate = createLeafCertificate(host, upstreamCertificate);

        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        keyStore.load(null, EMPTY_PASSWORD);
        keyStore.setKeyEntry("leaf", caKeyPair.getPrivate(), EMPTY_PASSWORD,
                new Certificate[]{leafCertificate, caCertificate});

        KeyManagerFactory keyManagerFactory = KeyManagerFactory.getInstance(
                KeyManagerFactory.getDefaultAlgorithm());
        keyManagerFactory.init(keyStore, EMPTY_PASSWORD);

        SSLContext context = SSLContext.getInstance("TLS");
        context.init(keyManagerFactory.getKeyManagers(), null, RANDOM);
        return context;
    }

    private X509Certificate createCaCertificate(KeyPair keyPair) throws Exception {
        Instant now = Instant.now();
        X500Name subject = new X500Name("CN=Sheep Solver Local Debug CA");
        JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                subject, serialNumber(), Date.from(now.minus(1, ChronoUnit.MINUTES)),
                Date.from(now.plus(3650, ChronoUnit.DAYS)), subject, keyPair.getPublic());
        builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(0));
        builder.addExtension(Extension.keyUsage, true,
                new KeyUsage(KeyUsage.keyCertSign | KeyUsage.cRLSign));
        return sign(builder, keyPair);
    }

    private X509Certificate createLeafCertificate(String host, X509Certificate upstreamCertificate)
            throws Exception {
        X500Name issuer = X500Name.getInstance(caCertificate.getSubjectX500Principal().getEncoded());
        X500Name subject = X500Name.getInstance(upstreamCertificate.getSubjectX500Principal().getEncoded());
        JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                issuer, upstreamCertificate.getSerialNumber(), upstreamCertificate.getNotBefore(),
                upstreamCertificate.getNotAfter(), subject, caKeyPair.getPublic());

        copyUpstreamExtensions(builder, upstreamCertificate);
        builder.addExtension(Extension.subjectAlternativeName, false,
                createSubjectAlternativeNames(host, upstreamCertificate));
        JcaX509ExtensionUtils extensionUtils = new JcaX509ExtensionUtils();
        builder.addExtension(Extension.subjectKeyIdentifier, false,
                extensionUtils.createSubjectKeyIdentifier(caKeyPair.getPublic()));
        builder.addExtension(Extension.authorityKeyIdentifier, false,
                extensionUtils.createAuthorityKeyIdentifier(caCertificate));
        return sign(builder, caKeyPair);
    }

    private static void copyUpstreamExtensions(JcaX509v3CertificateBuilder builder,
                                               X509Certificate upstreamCertificate) throws Exception {
        Set<String> critical = upstreamCertificate.getCriticalExtensionOIDs();
        Set<String> nonCritical = upstreamCertificate.getNonCriticalExtensionOIDs();
        Set<String> copied = new HashSet<>();
        if (critical != null) copied.addAll(critical);
        if (nonCritical != null) copied.addAll(nonCritical);

        for (String oid : copied) {
            if (REBUILT_EXTENSIONS.contains(oid)) continue;
            byte[] encodedValue = upstreamCertificate.getExtensionValue(oid);
            if (encodedValue == null) continue;
            ASN1OctetString outer = ASN1OctetString.getInstance(ASN1Primitive.fromByteArray(encodedValue));
            ASN1Encodable value = ASN1Primitive.fromByteArray(outer.getOctets());
            builder.addExtension(new ASN1ObjectIdentifier(oid),
                    critical != null && critical.contains(oid), value);
        }
    }

    private static GeneralNames createSubjectAlternativeNames(String host,
                                                              X509Certificate upstreamCertificate)
            throws Exception {
        Collection<GeneralName> names = new ArrayList<>();
        byte[] encodedSan = upstreamCertificate.getExtensionValue(Extension.subjectAlternativeName.getId());
        if (encodedSan != null) {
            ASN1OctetString outer = ASN1OctetString.getInstance(ASN1Primitive.fromByteArray(encodedSan));
            GeneralNames originalNames = GeneralNames.getInstance(ASN1Primitive.fromByteArray(outer.getOctets()));
            names.addAll(List.of(originalNames.getNames()));
        }

        int hostType = isIpAddress(host) ? GeneralName.iPAddress : GeneralName.dNSName;
        boolean hasHost = names.stream().anyMatch(name -> name.getTagNo() == hostType
                && host.equalsIgnoreCase(name.getName().toString()));
        if (!hasHost) {
            names.add(new GeneralName(hostType, host));
        }
        return new GeneralNames(names.toArray(GeneralName[]::new));
    }

    private static X509Certificate sign(JcaX509v3CertificateBuilder builder, KeyPair signer)
            throws Exception {
        ContentSigner contentSigner = new JcaContentSignerBuilder("SHA256withRSA")
                .build(signer.getPrivate());
        X509CertificateHolder holder = builder.build(contentSigner);
        return new JcaX509CertificateConverter().getCertificate(holder);
    }

    private static KeyPair generateRsaKeyPair() throws GeneralSecurityException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048, RANDOM);
        return generator.generateKeyPair();
    }

    private static BigInteger serialNumber() {
        return new BigInteger(159, RANDOM).setBit(158);
    }

    private static boolean isIpAddress(String host) {
        if (host.indexOf(':') >= 0) return true;
        return host.matches("\\d{1,3}(?:\\.\\d{1,3}){3}");
    }

    private static boolean isGameHost(String host) {
        String normalized = host.toLowerCase(java.util.Locale.ROOT);
        return normalized.equals("easygame2021.com") || normalized.endsWith(".easygame2021.com");
    }

    /** 返回当前 CA 是否已在 Windows 的受信任根证书库中。 */
    public boolean isTrustedByWindows() throws Exception {
        return isTrustedByWindows(caCertificate);
    }

    public static boolean isTrustedByWindows(X509Certificate certificate) throws Exception {
        KeyStore windowsRoots = KeyStore.getInstance("Windows-ROOT");
        windowsRoots.load(null, null);
        Enumeration<String> aliases = windowsRoots.aliases();
        while (aliases.hasMoreElements()) {
            Certificate trustedCertificate = windowsRoots.getCertificate(aliases.nextElement());
            if (certificate.equals(trustedCertificate)) return true;
        }
        return false;
    }
}
