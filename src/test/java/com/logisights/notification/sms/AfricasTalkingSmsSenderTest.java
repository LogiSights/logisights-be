package com.logisights.notification.sms;

import com.sun.net.httpserver.HttpServer;
import io.quarkus.rest.client.reactive.QuarkusRestClientBuilder;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Talks to a stand-in server, so the real request and reply formats are covered. */
@QuarkusTest
class AfricasTalkingSmsSenderTest {

    HttpServer server;
    AfricasTalkingSmsSender sender;
    volatile String reply;
    volatile String path;
    volatile String apiKey;
    volatile String form;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            path = exchange.getRequestURI().getPath();
            apiKey = exchange.getRequestHeaders().getFirst("apiKey");
            form = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] body = reply.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(201, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        sender = new AfricasTalkingSmsSender();
        sender.api = QuarkusRestClientBuilder.newBuilder()
                .baseUri(URI.create("http://localhost:" + server.getAddress().getPort()))
                .build(AfricasTalkingApi.class);
        sender.username = "logisight";
        sender.apiKey = "key";
        sender.senderId = Optional.empty();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private static String replyWith(int statusCode, String status) {
        return """
                {"SMSMessageData":{"Message":"Sent to 1/1 Total Cost: KES 0.8000","Recipients":[
                 {"statusCode":%d,"number":"+254712345678","status":"%s","cost":"KES 0.8000","messageId":"ATPid_1"}]}}
                """.formatted(statusCode, status);
    }

    @Test
    void sendsTheFormTheyDocument() {
        reply = replyWith(101, "Success");
        sender.send("254712345678", "PIN 123456 & more");

        assertThat(path).isEqualTo("/version1/messaging");
        assertThat(apiKey).isEqualTo("key");
        assertThat(form.split("&")).extracting(pair -> URLDecoder.decode(pair, StandardCharsets.UTF_8))
                .containsExactlyInAnyOrder("username=logisight", "to=+254712345678",
                        "message=PIN 123456 & more", "bulkSMSMode=1");

        sender.senderId = Optional.of("LOGISIGHT");
        sender.send("254712345678", "hello");
        assertThat(form).contains("from=LOGISIGHT");
    }

    @Test
    void aRefusalInsideASuccessfulReplyIsAnError() {
        reply = replyWith(405, "InsufficientBalance");
        assertThatThrownBy(() -> sender.send("254712345678", "hello")).hasMessageContaining("InsufficientBalance");

        reply = "{\"SMSMessageData\":{\"Message\":\"InvalidSenderId\",\"Recipients\":[]}}";
        assertThatThrownBy(() -> sender.send("254712345678", "hello")).hasMessageContaining("InvalidSenderId");
    }
}
