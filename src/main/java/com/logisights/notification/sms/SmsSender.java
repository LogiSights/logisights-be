package com.logisights.notification.sms;

/** Provider-agnostic SMS boundary, chosen by sms.provider. Calls may block, so make them in the background. */
public interface SmsSender {

    /** Sends to a number like 254712345678. */
    void send(String phone, String message);
}
