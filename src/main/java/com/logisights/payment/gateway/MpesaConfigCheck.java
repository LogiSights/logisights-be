package com.logisights.payment.gateway;

import io.quarkus.runtime.LaunchMode;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/** Refuses to start in production with settings that would let someone skip paying. */
@ApplicationScoped
public class MpesaConfigCheck {

    @ConfigProperty(name = "mpesa.mode")
    String mode;

    @ConfigProperty(name = "mpesa.consumer-key")
    String consumerKey;

    @ConfigProperty(name = "mpesa.callback-secret")
    String callbackSecret;

    void onStart(@Observes StartupEvent event) {
        check(LaunchMode.current());
    }

    void check(LaunchMode launchMode) {
        if (!mode.equals("daraja") && !mode.equals("simulated")) {
            throw new IllegalStateException("mpesa.mode must be daraja or simulated, not " + mode);
        }
        if (launchMode != LaunchMode.NORMAL) {
            return;
        }
        if (mode.equals("simulated")) {
            throw new IllegalStateException("mpesa.mode=simulated marks parcels paid for free and cannot run in production");
        }
        if (!consumerKey.equals("changeme") && callbackSecret.equals("changeme")) {
            throw new IllegalStateException("Set MPESA_CALLBACK_SECRET before taking real payments");
        }
    }
}
