package com.logisights.payment.gateway;

import com.logisights.common.AfterCommit;
import com.logisights.payment.dto.MpesaCallbackPayload;
import com.logisights.payment.service.MpesaService;
import io.quarkus.arc.lookup.LookupIfProperty;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * Stands in for M-Pesa on a developer machine: a moment after the prompt it reports the
 * payment as made, through the same callback handling the real provider uses. A phone
 * number ending in 0000 is declined. {@link MpesaConfigCheck} stops production using it.
 */
@ApplicationScoped
@LookupIfProperty(name = "mpesa.mode", stringValue = "simulated")
public class SimulatedGateway implements MpesaGateway {

    @Inject
    AfterCommit afterCommit;

    @Inject
    MpesaService mpesaService;

    @ConfigProperty(name = "mpesa.simulated-delay")
    Duration delay;

    @Override
    public String request(StkPush push) {
        String reference = "SIM-" + UUID.randomUUID();
        afterCommit.run("simulated M-Pesa callback", () -> {
            pause();
            mpesaService.handleCallback(result(reference, push));
        });
        return reference;
    }

    private void pause() {
        try {
            Thread.sleep(delay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static MpesaCallbackPayload result(String reference, StkPush push) {
        boolean declined = push.phone().endsWith("0000");
        var metadata = declined ? null : new MpesaCallbackPayload.CallbackMetadata(
                List.of(new MpesaCallbackPayload.Item("Amount", push.amountKes())));
        return new MpesaCallbackPayload(new MpesaCallbackPayload.Body(new MpesaCallbackPayload.StkCallback(
                "SIM", reference, declined ? 1032 : 0, declined ? "Request cancelled by user" : "Success", metadata)));
    }
}
