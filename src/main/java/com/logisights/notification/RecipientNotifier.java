package com.logisights.notification;

import com.logisights.common.Money;
import com.logisights.common.AfterCommit;
import com.logisights.notification.sms.SmsSender;
import com.logisights.parcel.entity.ParcelEntity;
import com.logisights.pickup.entity.PickupPointEntity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Keeps the person receiving a parcel informed, by SMS and also by email when the sender
 * gave one. They have no account, so links go to the public tracking page.
 */
@ApplicationScoped
public class RecipientNotifier {

    @Inject
    AfterCommit afterCommit;

    @Inject
    MailSender mailSender;

    @Inject
    Instance<SmsSender> smsSender;

    @ConfigProperty(name = "app.frontend-base-url")
    String frontendBaseUrl;

    /** Sent once a parcel is paid or collected, never at booking, so nobody can message strangers for free. */
    public void onTheWay(ParcelEntity parcel) {
        notify(parcel, "A parcel is coming to you",
                "Parcel " + parcel.trackingId + " is booked for you.", true);
    }

    public void outForDelivery(ParcelEntity parcel) {
        notify(parcel, "Your parcel is out for delivery",
                "Parcel " + parcel.trackingId + " is out for delivery.", true);
    }

    public void readyForPickup(ParcelEntity parcel, PickupPointEntity point) {
        notify(parcel, "Your parcel is ready for pickup",
                "Parcel " + parcel.trackingId + " is ready at " + point.name + ", " + point.address + ".", true);
    }

    public void delivered(ParcelEntity parcel) {
        notify(parcel, "Your parcel was delivered",
                "Parcel " + parcel.trackingId + " was delivered.", false);
    }

    private void notify(ParcelEntity parcel, String subject, String message, boolean withPin) {
        if (withPin && parcel.owesOnDelivery()) {
            message += " Have " + Money.ksh(parcel.toCollectKes()) + " ready, in cash or M-Pesa.";
        }
        String pin = withPin ? parcel.deliveryPin : null;
        String trackUrl = frontendBaseUrl + "/track/" + parcel.trackingId;
        String phone = parcel.recipientPhone;
        String sms = "LogiSight: " + message
                + (withPin ? " PIN " + pin + ". Share it only when you have the parcel. " + trackUrl : "");
        afterCommit.run("SMS about " + parcel.trackingId, () -> smsSender.get().send(phone, sms));

        if (parcel.recipientEmail != null && !parcel.recipientEmail.isBlank()) {
            mailSender.sendRecipientUpdate(parcel.recipientEmail, parcel.recipientName, subject, message, pin, trackUrl);
        }
    }
}
