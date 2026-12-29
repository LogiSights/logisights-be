package com.logisights.payment.gateway;

import io.quarkus.runtime.LaunchMode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MpesaConfigCheckTest {

    private static MpesaConfigCheck config(String mode, String consumerKey, String callbackSecret) {
        MpesaConfigCheck check = new MpesaConfigCheck();
        check.mode = mode;
        check.consumerKey = consumerKey;
        check.callbackSecret = callbackSecret;
        return check;
    }

    @Test
    void productionRefusesSimulatedPayments() {
        assertThatThrownBy(() -> config("simulated", "key", "secret").check(LaunchMode.NORMAL))
                .isInstanceOf(IllegalStateException.class);
        assertThatCode(() -> config("simulated", "key", "secret").check(LaunchMode.DEVELOPMENT))
                .doesNotThrowAnyException();
    }

    @Test
    void productionRefusesRealPaymentsWithTheDefaultSecret() {
        assertThatThrownBy(() -> config("daraja", "real-key", "changeme").check(LaunchMode.NORMAL))
                .isInstanceOf(IllegalStateException.class);
        assertThatCode(() -> config("daraja", "real-key", "long-random").check(LaunchMode.NORMAL))
                .doesNotThrowAnyException();
    }

    @Test
    void unknownModeIsRefusedEverywhere() {
        assertThatThrownBy(() -> config("sandbox", "key", "secret").check(LaunchMode.TEST))
                .isInstanceOf(IllegalStateException.class);
    }
}
