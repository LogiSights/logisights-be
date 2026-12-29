package com.logisights.payment.gateway;

import com.logisights.common.ApiException;
import com.logisights.payment.client.DarajaApi;
import com.logisights.payment.dto.DarajaStkPushRequest;
import com.logisights.payment.dto.DarajaStkPushResponse;
import io.quarkus.arc.lookup.LookupIfProperty;
import io.quarkus.logging.Log;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.rest.client.inject.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Base64;

@ApplicationScoped
@LookupIfProperty(name = "mpesa.mode", stringValue = "daraja")
public class DarajaGateway implements MpesaGateway {

    private static final DateTimeFormatter TIMESTAMP_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    @RestClient
    DarajaApi darajaApi;

    @ConfigProperty(name = "mpesa.consumer-key")
    String consumerKey;

    @ConfigProperty(name = "mpesa.consumer-secret")
    String consumerSecret;

    @ConfigProperty(name = "mpesa.shortcode")
    String shortcode;

    @ConfigProperty(name = "mpesa.passkey")
    String passkey;

    @ConfigProperty(name = "mpesa.callback-url")
    String callbackUrl;

    @ConfigProperty(name = "mpesa.callback-secret")
    String callbackSecret;

    @Override
    public String request(StkPush push) {
        String timestamp = LocalDateTime.now(ZoneId.of("Africa/Nairobi")).format(TIMESTAMP_FORMAT);
        String password = base64(shortcode + passkey + timestamp);
        var request = new DarajaStkPushRequest(
                shortcode,
                password,
                timestamp,
                "CustomerPayBillOnline",
                Long.toString(push.amountKes()),
                push.phone(),
                shortcode,
                push.phone(),
                callbackUrl + "/" + callbackSecret,
                push.accountReference(),
                "Logisights delivery"
        );
        try {
            String accessToken = darajaApi.getAccessToken("client_credentials",
                    "Basic " + base64(consumerKey + ":" + consumerSecret)).accessToken();
            DarajaStkPushResponse response = darajaApi.stkPush("Bearer " + accessToken, request);
            if (!"0".equals(response.ResponseCode())) {
                Log.error("M-Pesa refused the prompt: " + response.ResponseDescription());
                throw unavailable();
            }
            return response.CheckoutRequestID();
        } catch (WebApplicationException | ProcessingException e) {
            Log.error("M-Pesa request failed", e);
            throw unavailable();
        }
    }

    private static ApiException unavailable() {
        return new ApiException(Response.Status.BAD_GATEWAY, "M-Pesa could not send the prompt. Try again shortly.");
    }

    private static String base64(String value) {
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }
}
