package com.logisights.payment.gateway;

import com.logisights.common.ApiException;
import com.logisights.payment.client.DarajaApi;
import com.logisights.payment.dto.DarajaStkPushRequest;
import com.logisights.payment.dto.DarajaStkPushResponse;
import com.logisights.payment.dto.DarajaTokenResponse;
import jakarta.ws.rs.ProcessingException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DarajaGatewayTest {

    private static final StkPush PUSH = new StkPush("254712345678", 313, "LGS-ABC123");

    @Mock
    DarajaApi darajaApi;

    DarajaGateway gateway;

    @BeforeEach
    void setUp() {
        gateway = new DarajaGateway();
        gateway.darajaApi = darajaApi;
        gateway.consumerKey = "key";
        gateway.consumerSecret = "secret";
        gateway.shortcode = "174379";
        gateway.passkey = "passkey";
        gateway.callbackUrl = "https://api.example.com/payments/mpesa/callback";
        gateway.callbackSecret = "s3cret";
    }

    @Test
    void sendsTheAmountAndTheSecretCallback() {
        when(darajaApi.getAccessToken(anyString(), anyString())).thenReturn(new DarajaTokenResponse("token", "3599"));
        when(darajaApi.stkPush(eq("Bearer token"), any()))
                .thenReturn(new DarajaStkPushResponse("m", "ws_CO_1", "0", "ok", "ok"));

        assertThat(gateway.request(PUSH)).isEqualTo("ws_CO_1");

        ArgumentCaptor<DarajaStkPushRequest> sent = ArgumentCaptor.forClass(DarajaStkPushRequest.class);
        verify(darajaApi).stkPush(anyString(), sent.capture());
        assertThat(sent.getValue().Amount()).isEqualTo("313");
        assertThat(sent.getValue().CallBackURL()).isEqualTo("https://api.example.com/payments/mpesa/callback/s3cret");
    }

    @Test
    void refusalAndNetworkFailureBecomeAReadableError() {
        when(darajaApi.getAccessToken(anyString(), anyString()))
                .thenReturn(new DarajaTokenResponse("token", "3599"))
                .thenThrow(new ProcessingException("timeout"));
        when(darajaApi.stkPush(anyString(), any()))
                .thenReturn(new DarajaStkPushResponse("m", null, "1", "refused", null));

        assertThatThrownBy(() -> gateway.request(PUSH)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> gateway.request(PUSH)).isInstanceOf(ApiException.class);
    }
}
