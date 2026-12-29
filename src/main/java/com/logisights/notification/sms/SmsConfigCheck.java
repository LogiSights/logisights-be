package com.logisights.notification.sms;

import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/** Fails at startup instead of on the first message when SMS is switched on without an account. */
@ApplicationScoped
public class SmsConfigCheck {

    @ConfigProperty(name = "sms.provider")
    String provider;

    @ConfigProperty(name = "sms.africastalking.username")
    String username;

    @ConfigProperty(name = "sms.africastalking.api-key")
    String apiKey;

    void onStart(@Observes StartupEvent event) {
        check();
    }

    void check() {
        if (provider.equals("log")) {
            return;
        }
        if (!provider.equals("africastalking")) {
            throw new IllegalStateException("sms.provider must be log or africastalking, not " + provider);
        }
        if (username.equals("changeme") || apiKey.equals("changeme")) {
            throw new IllegalStateException("Set AT_USERNAME and AT_API_KEY before switching SMS on");
        }
    }
}
