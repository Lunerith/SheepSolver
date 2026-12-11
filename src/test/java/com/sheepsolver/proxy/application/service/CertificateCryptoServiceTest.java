package com.sheepsolver.proxy.application.service;

import com.sheepsolver.common.domain.exception.BusinessException;
import com.sheepsolver.proxy.domain.model.CertificateMaterial;
import com.sheepsolver.proxy.infrastructure.properties.CertificateProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 证书文件创建和恢复测试
 *
 * @author Lunerith
 * @since 1.0.0
 */
class CertificateCryptoServiceTest {

    @TempDir Path directory;

    private CertificateCryptoService createService() {
        CertificateProperties properties = new CertificateProperties();
        properties.setKeyStorePath(directory.resolve("proxy-ca.p12"));
        properties.setCertificatePath(directory.resolve("proxy-ca.cer"));
        return new CertificateCryptoService(properties);
    }

    @Test
    void existingKeyStoreIsNeverOverwritten() throws Exception {
        byte[] original = {1, 2, 3, 4};
        Path keyStore = directory.resolve("proxy-ca.p12");
        Files.write(keyStore, original);

        BusinessException failure = assertThrows(BusinessException.class, () -> createService().create());
        assertEquals("CERTIFICATE_ALREADY_EXISTS", failure.getCode());
        assertArrayEquals(original, Files.readAllBytes(keyStore));
        assertFalse(Files.exists(directory.resolve("proxy-ca.cer")));
    }

    @Test
    void existingCertificateIsNeverOverwritten() throws Exception {
        byte[] original = {5, 6, 7};
        Path certificate = directory.resolve("proxy-ca.cer");
        Files.write(certificate, original);

        BusinessException failure = assertThrows(BusinessException.class, () -> createService().create());
        assertEquals("CERTIFICATE_ALREADY_EXISTS", failure.getCode());
        assertArrayEquals(original, Files.readAllBytes(certificate));
        assertFalse(Files.exists(directory.resolve("proxy-ca.p12")));
    }

    @Test
    void restoresMissingCertificateFromExistingKeyStoreWithoutChangingKeyStore() throws Exception {
        CertificateCryptoService service = createService();
        CertificateMaterial created = service.create();
        Path keyStore = directory.resolve("proxy-ca.p12");
        Path certificate = directory.resolve("proxy-ca.cer");
        byte[] originalKeyStore = Files.readAllBytes(keyStore);

        Files.delete(certificate);
        CertificateMaterial recovered = service.restoreMissingCertificate();

        assertEquals(created.certificate(), recovered.certificate());
        assertEquals(created.certificate(), service.readCertificate());
        assertArrayEquals(originalKeyStore, Files.readAllBytes(keyStore));
        assertEquals("CERTIFICATE_FILE_ALREADY_EXISTS",
                assertThrows(BusinessException.class, service::restoreMissingCertificate).getCode());
    }

    @Test
    void competingCreatorsCannotOverwriteEachOther() throws Exception {
        CertificateCryptoService first = createService();
        CertificateCryptoService second = createService();
        CountDownLatch gate = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(2)) {
            Future<Boolean> a = executor.submit(() -> createAfterGate(first, gate));
            Future<Boolean> b = executor.submit(() -> createAfterGate(second, gate));
            gate.countDown();

            assertNotEquals(a.get(), b.get(), "同一路径只能有一个创建操作成功");
        }

        assertEquals(first.load().certificate(), first.readCertificate());
    }

    private boolean createAfterGate(CertificateCryptoService service, CountDownLatch gate) throws Exception {
        gate.await();
        try {
            service.create();
            return true;
        } catch (BusinessException failure) {
            assertTrue(failure.getCode().equals("CERTIFICATE_ALREADY_EXISTS")
                    || failure.getCode().equals("CERTIFICATE_KEY_STORE_ALREADY_EXISTS"));
            return false;
        }
    }
}
