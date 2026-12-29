package com.logisights.pickup.resource;

import com.logisights.common.ParcelCity;
import com.logisights.pickup.dto.PickupPointDto;
import com.logisights.pickup.service.PickupService;
import io.quarkus.security.Authenticated;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import java.util.List;

@Path("/pickup-points")
@Produces(MediaType.APPLICATION_JSON)
@Authenticated
public class PickupPointResource {

    @Inject
    PickupService pickupService;

    @GET
    public List<PickupPointDto> list(@QueryParam("city") ParcelCity city) {
        return pickupService.listPoints(city);
    }
}
