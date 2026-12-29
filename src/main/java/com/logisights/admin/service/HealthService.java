package com.logisights.admin.service;

import com.logisights.admin.dto.ServiceHealthDto;
import com.logisights.admin.dto.ServiceHealthDto.Status;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.List;

/** Reports only what can be known without contacting a provider: whether each one is set up. */
@ApplicationScoped
public class HealthService {

    private static final String UNSET = "changeme";

    @Inject
    EntityManager entityManager;

    @ConfigProperty(name = "resend.api-key")
    String resendApiKey;

    @ConfigProperty(name = "mpesa.mode")
    String mpesaMode;

    @ConfigProperty(name = "mpesa.consumer-key")
    String mpesaConsumerKey;

    @ConfigProperty(name = "sms.provider")
    String smsProvider;

    @ConfigProperty(name = "predictions.service-key")
    String predictionsKey;

    public List<ServiceHealthDto> check() {
        return List.of(database(), payments(), email(), sms(),
                configured("Predictions", predictionsKey));
    }

    private ServiceHealthDto database() {
        try {
            entityManager.createNativeQuery("select 1").getSingleResult();
            return new ServiceHealthDto("Database", Status.OPERATIONAL, "Connected");
        } catch (PersistenceException e) {
            return new ServiceHealthDto("Database", Status.DOWN, "Not reachable");
        }
    }

    private ServiceHealthDto payments() {
        if (mpesaMode.equals("simulated")) {
            return new ServiceHealthDto("M-Pesa payments", Status.DEGRADED, "Simulated, no money moves");
        }
        return configured("M-Pesa payments", mpesaConsumerKey);
    }

    private ServiceHealthDto email() {
        return configured("Email", resendApiKey);
    }

    private ServiceHealthDto sms() {
        return smsProvider.equals("log")
                ? new ServiceHealthDto("SMS", Status.NOT_CONFIGURED, "No SMS provider set")
                : new ServiceHealthDto("SMS", Status.OPERATIONAL, "Configured");
    }

    private static ServiceHealthDto configured(String name, String key) {
        return key.isBlank() || key.equals(UNSET)
                ? new ServiceHealthDto(name, Status.NOT_CONFIGURED, "No API key set")
                : new ServiceHealthDto(name, Status.OPERATIONAL, "Configured");
    }
}
