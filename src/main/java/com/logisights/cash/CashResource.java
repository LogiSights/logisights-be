package com.logisights.cash;

import com.logisights.common.CurrentUser;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;

@Path("/cash")
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed("SENDER")
public class CashResource {

    @Inject
    CashService cashService;

    @Inject
    CurrentUser currentUser;

    @GET
    @Path("/owed")
    public OwedDto owed() {
        return cashService.owedTo(currentUser.id());
    }
}
