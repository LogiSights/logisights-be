package com.logisights.notification.sms;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import java.util.List;

/** The one Africa's Talking call we use. */
@RegisterRestClient(configKey = "africastalking-api")
@Path("/version1/messaging")
public interface AfricasTalkingApi {

    @POST
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    Reply send(@HeaderParam("apiKey") String apiKey,
               @FormParam("username") String username,
               @FormParam("to") String to,
               @FormParam("message") String message,
               @FormParam("from") String from,
               @FormParam("bulkSMSMode") int bulkSmsMode);

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Reply(@JsonProperty("SMSMessageData") MessageData data) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record MessageData(@JsonProperty("Message") String message,
                       @JsonProperty("Recipients") List<Recipient> recipients) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Recipient(int statusCode, String status) {

        /** 100 is processed, 101 sent and 102 queued. Everything else is a refusal. */
        boolean isAccepted() {
            return statusCode >= 100 && statusCode <= 102;
        }
    }
}
