package com.gate.common;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

class DemoConfigurationCheckTest {
    private MockEnvironment valid() {
        return new MockEnvironment().withProperty("TOSS_CLIENT_KEY", "test_gck_example")
            .withProperty("TOSS_SECRET_KEY", "test_gsk_example")
            .withProperty("spring.datasource.password", "random-test-password-123");
    }
    @Test void acceptsConfiguredTestEnvironment() {
        assertDoesNotThrow(() -> new DemoConfigurationCheck(valid()).run(null));
    }
    @Test void refusesLivePaymentCredentials() {
        assertThrows(IllegalStateException.class, () -> new DemoConfigurationCheck(
            valid().withProperty("TOSS_SECRET_KEY", "live_gsk_example")).run(null));
    }
    @Test void refusesWeakDatabasePassword() {
        assertThrows(IllegalStateException.class, () -> new DemoConfigurationCheck(
            valid().withProperty("spring.datasource.password", "gate")).run(null));
    }
}
