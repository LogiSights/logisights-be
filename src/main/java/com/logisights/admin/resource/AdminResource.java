package com.logisights.admin.resource;

import com.logisights.admin.service.HealthService;
import com.logisights.common.CurrentUser;
import com.logisights.intelligence.DeliveryExport;
import com.logisights.intelligence.FlagService;
import com.logisights.intelligence.dto.FlaggedParcelDto;
import com.logisights.common.ParcelCity;
import com.logisights.common.ParcelStatus;
import com.logisights.dispatch.DispatchDto;
import com.logisights.dispatch.DispatchService;
import com.logisights.dispatch.UpdateDispatchRequest;
import com.logisights.parcel.dto.UpdateStatusRequest;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.core.Response;
import com.logisights.admin.dto.*;
import com.logisights.admin.service.AdminService;
import com.logisights.auth.dto.UserDto;
import com.logisights.parcel.dto.ParcelDto;
import com.logisights.parcel.service.ParcelService;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;

import java.util.List;
import java.util.UUID;

@Path("/admin")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@RolesAllowed("ADMIN")
public class AdminResource {

    @Inject
    AdminService adminService;

    @Inject
    ParcelService parcelService;

    @Inject
    HealthService healthService;

    @Inject
    FlagService flagService;

    @Inject
    DeliveryExport deliveryExport;

    @Inject
    DispatchService dispatchService;

    @Inject
    CurrentUser currentUser;

    @PATCH
    @Path("/parcels/{id}/assign-driver")
    public ParcelDto assignDriver(@PathParam("id") UUID id, @Valid AssignDriverRequest request) {
        return parcelService.assignDriver(id, request.driverId());
    }

    @GET
    @Path("/parcels")
    public AdminParcelPageDto listParcels(@QueryParam("status") ParcelStatus status,
                                          @QueryParam("city") ParcelCity city,
                                          @QueryParam("needsDriver") @DefaultValue("false") boolean needsDriver,
                                          @QueryParam("page") @DefaultValue("0") int page,
                                          @QueryParam("size") @DefaultValue("50") int size) {
        return adminService.listParcels(status, city, needsDriver, page, size);
    }

    @PATCH
    @Path("/parcels/{id}/status")
    public ParcelDto updateParcelStatus(@PathParam("id") UUID id, @Valid UpdateStatusRequest request) {
        return parcelService.updateByAdmin(id, currentUser.id(), request);
    }

    @GET
    @Path("/flags")
    public List<FlaggedParcelDto> listFlags() {
        return flagService.open();
    }

    @POST
    @Path("/flags/{parcelId}/clear")
    @Consumes(MediaType.WILDCARD)
    public void clearFlag(@PathParam("parcelId") UUID parcelId) {
        flagService.clear(parcelId, currentUser.id());
    }

    /** Training data for the prediction service. */
    @GET
    @Path("/deliveries/export")
    @Produces("text/csv")
    public String exportDeliveries() {
        return deliveryExport.csv();
    }

    @GET
    @Path("/drivers")
    public List<AdminDriverDto> listDrivers() {
        return adminService.listDrivers();
    }

    @PATCH
    @Path("/drivers/{id}/city")
    public UserDto updateDriverCity(@PathParam("id") UUID id, @Valid UpdateDriverCityRequest request) {
        return adminService.updateDriverCity(id, request.city());
    }

    @GET
    @Path("/dispatch")
    public DispatchDto dispatch() {
        return dispatchService.status();
    }

    @PATCH
    @Path("/dispatch")
    public DispatchDto updateDispatch(@Valid UpdateDispatchRequest request) {
        return dispatchService.setAutoAssign(request.autoAssign());
    }

    @GET
    @Path("/pickup-points")
    public List<AdminPickupPointDto> listPickupPoints() {
        return adminService.listPickupPoints();
    }

    @POST
    @Path("/pickup-points")
    public Response createPickupPoint(@Valid SavePickupPointRequest request) {
        return Response.status(Response.Status.CREATED).entity(adminService.createPickupPoint(request)).build();
    }

    @PUT
    @Path("/pickup-points/{id}")
    public AdminPickupPointDto updatePickupPoint(@PathParam("id") UUID id, @Valid SavePickupPointRequest request) {
        return adminService.updatePickupPoint(id, request);
    }

    @GET
    @Path("/health")
    public List<ServiceHealthDto> health() {
        return healthService.check();
    }

    @GET
    @Path("/users")
    public List<UserDto> listUsers() {
        return adminService.listUsers();
    }

    @PATCH
    @Path("/users/{id}/status")
    public UserDto updateUserStatus(@PathParam("id") UUID id, @Valid UpdateUserStatusRequest request) {
        return adminService.updateUserStatus(id, request.status());
    }

    @GET
    @Path("/stats/summary")
    public AdminStatsSummaryDto summary() {
        return adminService.summary();
    }

    @GET
    @Path("/stats/delivery-trend")
    public List<DeliveryTrendPointDto> deliveryTrend(@QueryParam("days") @DefaultValue("14") int days) {
        return adminService.deliveryTrend(days);
    }

    @GET
    @Path("/stats/status-breakdown")
    public List<StatusBreakdownDto> statusBreakdown() {
        return adminService.statusBreakdown();
    }

    @GET
    @Path("/stats/top-cities")
    public List<TopCityDto> topCities() {
        return adminService.topCities();
    }
}
