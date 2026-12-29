package com.logisights.notification.sms;

import io.quarkus.arc.lookup.LookupIfProperty;
import io.quarkus.logging.Log;
import io.quarkus.runtime.LaunchMode;
import jakarta.enterprise.context.ApplicationScoped;

/** Used until an SMS account is set up. */
@ApplicationScoped
@LookupIfProperty(name = "sms.provider", stringValue = "log")
public class LogSmsSender implements SmsSender {

    @Override
    public void send(String phone, String message) {
        // Messages can hold a delivery PIN, so only ever log the text on a developer machine.
        String text = LaunchMode.current() == LaunchMode.DEVELOPMENT ? ": " + message : "";
        Log.info("SMS not sent, sms.provider is log" + text);
    }
}
