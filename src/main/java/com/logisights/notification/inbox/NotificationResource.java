package com.logisights.notification.inbox;

import com.logisights.common.CurrentUser;
import io.quarkus.security.Authenticated;
import jakarta.inject.Inject;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import java.util.Map;
import java.util.UUID;

/** Everyone reads only their own inbox. */
@Path("/notifications")
@Produces(MediaType.APPLICATION_JSON)
@Authenticated
public class NotificationResource {

    @Inject
    InboxService inboxService;

    @Inject
    CurrentUser currentUser;

    @GET
    public InboxDto list(@QueryParam("unread") @DefaultValue("false") boolean unreadOnly,
                         @QueryParam("type") NotificationType type,
                         @QueryParam("size") @DefaultValue("100") int size) {
        return inboxService.list(currentUser.id(), unreadOnly, type, size);
    }

    @POST
    @Path("/{id}/read")
    public void markRead(@PathParam("id") UUID id) {
        inboxService.markRead(currentUser.id(), id);
    }

    @POST
    @Path("/read-all")
    public Map<String, Integer> markAllRead() {
        return Map.of("marked", inboxService.markAllRead(currentUser.id()));
    }
}
