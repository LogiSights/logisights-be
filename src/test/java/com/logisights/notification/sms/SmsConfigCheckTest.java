package com.logisights.notification.sms;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SmsConfigCheckTest {

    private static SmsConfigCheck config(String provider, String username, String apiKey) {
        SmsConfigCheck check = new SmsConfigCheck();
        check.provider = provider;
        check.username = username;
        check.apiKey = apiKey;
        return check;
    }

    @Test
    void anAccountIsNeededOnlyWhenSmsIsOn() {
        assertThatCode(() -> config("log", "changeme", "changeme").check()).doesNotThrowAnyException();
        assertThatCode(() -> config("africastalking", "logisight", "key").check()).doesNotThrowAnyException();
        assertThatThrownBy(() -> config("africastalking", "logisight", "changeme").check())
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> config("africastalking", "changeme", "key").check())
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> config("twilio", "logisight", "key").check())
                .isInstanceOf(IllegalStateException.class);
    }
}
