package com.logisights.pickup.resource;

import com.logisights.common.CurrentUser;
import com.logisights.pickup.dto.PickupActivityDto;
import com.logisights.pickup.dto.PickupInventoryDto;
import com.logisights.pickup.dto.PickupPointDto;
import com.logisights.pickup.dto.PickupSummaryDto;
import com.logisights.pickup.dto.RecordActivityRequest;
import com.logisights.pickup.service.PickupService;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import java.util.List;

@Path("/pickup")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@RolesAllowed("PICKUP")
public class PickupResource {

    @Inject
    PickupService pickupService;

    @Inject
    CurrentUser currentUser;

    @GET
    @Path("/points")
    public List<PickupPointDto> myPoints() {
        return pickupService.pointsFor(currentUser.id());
    }

    @GET
    @Path("/inventory")
    public List<PickupInventoryDto> inventory() {
        return pickupService.inventoryFor(currentUser.id());
    }

    @GET
    @Path("/summary")
    public PickupSummaryDto summary() {
        return pickupService.summary(currentUser.id());
    }

    @GET
    @Path("/activity")
    public List<PickupActivityDto> activity() {
        return pickupService.recentActivity(currentUser.id());
    }

    @POST
    @Path("/activity")
    public PickupActivityDto recordActivity(@Valid RecordActivityRequest request) {
        return pickupService.recordActivity(currentUser.id(), request);
    }
}
