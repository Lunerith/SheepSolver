package com.sheepsolver.desktop;

import com.sheepsolver.SheepProxyService.CertificateState;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CertificateSetupStateTest {
    @Test void existingKeyStoreRequiresOriginalPasswordEvenWhenCertificateIsUntrusted() {
        assertFalse(SheepDesktopApplication.needsNewCertificate(new CertificateState(true, true, false), true));
        assertFalse(SheepDesktopApplication.needsNewCertificate(new CertificateState(true, false, false), true));
        assertFalse(SheepDesktopApplication.needsNewCertificate(new CertificateState(true, true, true), true));
        assertTrue(SheepDesktopApplication.needsNewCertificate(new CertificateState(false, false, false), false));
    }
}
