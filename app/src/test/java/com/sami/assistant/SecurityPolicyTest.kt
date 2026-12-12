package com.sami.assistant

import com.sami.assistant.core.SecurityPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityPolicyTest {
    @Test fun blocksOtpAndPasswordsFromMemory() {
        assertFalse(SecurityPolicy.sanitizeForMemory("ব্যাংক", "আমার OTP 482910"))
        assertFalse(SecurityPolicy.sanitizeForMemory("password", "secret123"))
        assertTrue(SecurityPolicy.sanitizeForMemory("ভাষা", "বাংলা"))
    }

    @Test fun blocksUnapprovedFinancialActions() {
        assertTrue(SecurityPolicy.isProhibitedFinancialRequest("বিকাশে ৫০০ টাকা পাঠাও"))
        assertFalse(SecurityPolicy.isProhibitedFinancialRequest("আমাকে সকাল ৭টায় ঘুম থেকে ডাকবে"))
    }
}
