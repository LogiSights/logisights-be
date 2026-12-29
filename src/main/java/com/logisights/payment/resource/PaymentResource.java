package com.logisights.payment.resource;

import com.logisights.payment.dto.CollectRequest;
import com.logisights.common.CurrentUser;
import com.logisights.payment.dto.MpesaCallbackPayload;
import com.logisights.payment.dto.PaymentDto;
import com.logisights.payment.dto.StkPushInitiateRequest;
import com.logisights.payment.service.MpesaService;
import jakarta.annotation.security.PermitAll;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.UUID;

@Path("/payments/mpesa")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class PaymentResource {

    @Inject
    MpesaService mpesaService;

    @Inject
    CurrentUser currentUser;

    @POST
    @Path("/stk-push")
    @RolesAllowed("SENDER")
    public PaymentDto initiate(@Valid StkPushInitiateRequest request) {
        return mpesaService.initiateStkPush(currentUser.id(), request);
    }

    /** For the driver or agent handing the parcel over. */
    @POST
    @Path("/collect")
    @RolesAllowed({"DRIVER", "PICKUP"})
    public PaymentDto collect(@Valid CollectRequest request) {
        return mpesaService.collect(currentUser.id(), request);
    }

    @GET
    @Path("/{id}")
    @RolesAllowed({"SENDER", "DRIVER", "PICKUP"})
    public PaymentDto get(@PathParam("id") UUID id) {
        return mpesaService.getForRequester(id, currentUser.id());
    }

    /**
     * Public webhook Safaricom calls back on. Daraja cannot send a bearer token, so the
     * secret in the path, known only to us and Safaricom, is what proves the caller.
     * Put it behind an IP allowlist at the ingress in production as well.
     */
    @POST
    @Path("/callback/{secret}")
    @PermitAll
    public Response callback(@PathParam("secret") String secret, MpesaCallbackPayload payload) {
        if (!mpesaService.isCallbackSecret(secret)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }
        mpesaService.handleCallback(payload);
        return Response.ok().build();
    }
}
