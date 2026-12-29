package com.logisights.notification.sms;

import io.quarkus.arc.lookup.LookupIfProperty;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.rest.client.inject.RestClient;

import java.util.Optional;

@ApplicationScoped
@LookupIfProperty(name = "sms.provider", stringValue = "africastalking")
public class AfricasTalkingSmsSender implements SmsSender {

    private static final int SENDER_PAYS = 1;

    @RestClient
    AfricasTalkingApi api;

    @ConfigProperty(name = "sms.africastalking.username")
    String username;

    @ConfigProperty(name = "sms.africastalking.api-key")
    String apiKey;

    /** A name or short code registered with Africa's Talking. Without one they use a shared number. */
    @ConfigProperty(name = "sms.africastalking.sender-id")
    Optional<String> senderId;

    @Override
    public void send(String phone, String message) {
        var data = api.send(apiKey, username, "+" + phone, message, senderId.orElse(null), SENDER_PAYS).data();
        // They answer 201 even when nothing was sent, with the reason in the body.
        if (data == null || data.recipients() == null || data.recipients().isEmpty()) {
            throw new IllegalStateException("Africa's Talking sent nothing: " + (data == null ? "empty reply" : data.message()));
        }
        var recipient = data.recipients().getFirst();
        if (!recipient.isAccepted()) {
            throw new IllegalStateException("Africa's Talking refused the SMS: "
                    + recipient.statusCode() + " " + recipient.status());
        }
    }
}
