package com.logisights.parcel.resource;

import com.logisights.parcel.dto.PriceListDto;
import com.logisights.parcel.service.PricingService;
import jakarta.annotation.security.PermitAll;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

/** Open to anyone, because visitors see the price before they register. */
@Path("/public/prices")
@Produces(MediaType.APPLICATION_JSON)
@PermitAll
public class PriceResource {

    @Inject
    PricingService pricingService;

    @GET
    public PriceListDto prices() {
        return pricingService.priceList();
    }
}
