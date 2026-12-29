package com.logisights.cash;

import com.logisights.common.CurrentUser;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;

@Path("/admin/cash")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@RolesAllowed("ADMIN")
public class AdminCashResource {

    @Inject
    CashService cashService;

    @Inject
    CurrentUser currentUser;

    @GET
    public CashOverviewDto overview() {
        return cashService.overview();
    }

    @POST
    @Path("/hand-ins")
    public CashOverviewDto confirmHandIn(@Valid HandInRequest request) {
        return cashService.confirmHandIn(currentUser.id(), request);
    }

    @POST
    @Path("/payouts")
    public CashOverviewDto recordPayout(@Valid PayoutRequest request) {
        return cashService.recordPayout(currentUser.id(), request);
    }
}
