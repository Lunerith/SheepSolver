package com.sheepsolver;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class CertificatePreparationTest {
    @TempDir Path directory;
    @Test void createsAndUnlocksCertificateWithoutInstallingIt() throws Exception {
        Path store = directory.resolve("ca.p12");
        Path certificate = directory.resolve("ca.cer");
        char[] password = "test-password-123".toCharArray();
        new SheepMitmManager(store, certificate, password);
        assertTrue(Files.isRegularFile(store));
        assertTrue(Files.isRegularFile(certificate));
        X509Certificate first;
        try (var input = Files.newInputStream(certificate)) {
            first = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(input);
        }
        first.verify(first.getPublicKey());
        new SheepMitmManager(store, certificate, password);
        try (var input = Files.newInputStream(certificate)) {
            assertEquals(first, CertificateFactory.getInstance("X.509").generateCertificate(input));
        }
        var incorrect = assertThrows(IllegalStateException.class, () -> new SheepMitmManager(store, certificate, "incorrect".toCharArray()));
        assertTrue(incorrect.getMessage().contains("密码错误"));
    }

}
