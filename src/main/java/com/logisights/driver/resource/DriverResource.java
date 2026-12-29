package com.logisights.driver.resource;

import com.logisights.common.CurrentUser;
import com.logisights.driver.dto.AvailabilityRequest;
import com.logisights.driver.dto.DriverEarningsSummaryDto;
import com.logisights.driver.dto.DriverTaskDto;
import com.logisights.driver.service.DriverService;
import com.logisights.parcel.dto.ParcelDto;
import com.logisights.parcel.dto.UpdateStatusRequest;
import com.logisights.parcel.service.ParcelService;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import java.util.List;
import java.util.UUID;

@Path("/driver")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@RolesAllowed("DRIVER")
public class DriverResource {

    @Inject
    ParcelService parcelService;

    @Inject
    DriverService driverService;

    @Inject
    CurrentUser currentUser;

    @GET
    @Path("/tasks")
    public List<DriverTaskDto> myTasks() {
        return parcelService.listForDriver(currentUser.id());
    }

    @PATCH
    @Path("/tasks/{id}/status")
    public ParcelDto updateTaskStatus(@PathParam("id") UUID id, @Valid UpdateStatusRequest request) {
        return parcelService.updateByDriver(id, currentUser.id(), request);
    }

    @POST
    @Path("/tasks/{id}/take-over")
    public ParcelDto takeOver(@PathParam("id") UUID id) {
        return parcelService.takeOver(id, currentUser.id());
    }

    @GET
    @Path("/earnings")
    public DriverEarningsSummaryDto earnings() {
        return driverService.earningsSummary(currentUser.id());
    }

    @PATCH
    @Path("/availability")
    public DriverEarningsSummaryDto setAvailability(@Valid AvailabilityRequest request) {
        return driverService.setAvailable(currentUser.id(), request.available());
    }
}
