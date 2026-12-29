package com.logisights.parcel.resource;

import com.logisights.common.CurrentUser;
import com.logisights.parcel.dto.BookParcelRequest;
import com.logisights.parcel.dto.DeliveryPinDto;
import com.logisights.parcel.dto.ParcelDto;
import com.logisights.parcel.dto.ParcelHistoryDto;
import com.logisights.parcel.service.ParcelService;
import io.quarkus.security.Authenticated;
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

import java.util.List;

@Path("/parcels")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Authenticated
public class ParcelResource {

    @Inject
    ParcelService parcelService;

    @Inject
    CurrentUser currentUser;

    @POST
    @RolesAllowed("SENDER")
    public Response book(@Valid BookParcelRequest request) {
        ParcelDto parcel = parcelService.book(currentUser.id(), request);
        return Response.status(Response.Status.CREATED).entity(parcel).build();
    }

    @GET
    @RolesAllowed("SENDER")
    public List<ParcelDto> listMine() {
        return parcelService.listForSender(currentUser.id());
    }

    @GET
    @Path("/{trackingId}")
    public ParcelDto getByTrackingId(@PathParam("trackingId") String trackingId) {
        return parcelService.getVisible(trackingId, currentUser.id(), currentUser.role());
    }

    @GET
    @Path("/{trackingId}/pin")
    @RolesAllowed("SENDER")
    public DeliveryPinDto pin(@PathParam("trackingId") String trackingId) {
        return parcelService.pin(trackingId, currentUser.id());
    }

    @GET
    @Path("/{trackingId}/history")
    public List<ParcelHistoryDto> history(@PathParam("trackingId") String trackingId) {
        return parcelService.history(trackingId, currentUser.id(), currentUser.role());
    }
}
