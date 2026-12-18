package com.paylink.paylink_backend.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

class BillerIntegrationTests {

    @Test
    void electroCoMapsInquiryPaymentAndFailure() throws IOException {
        String secret = "test-electroco-secret";
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> inquirySignature = new AtomicReference<>();
        server.createContext("/api/v2/bills/MTR-1", exchange -> {
            inquirySignature.set(exchange.getRequestHeaders().getFirst("X-ElectroCo-Signature"));
            sendJson(exchange, 200, """
                    {"meter_id":"MTR-1","subscriber_name":"Ahmed","amount_due_piasters":35250,
                     "currency":"EGP","status":"UNPAID"}
                    """);
        });
        AtomicReference<String> paymentBody = new AtomicReference<>();
        AtomicReference<String> paymentSignature = new AtomicReference<>();
        server.createContext("/api/v2/payments", exchange -> {
            paymentSignature.set(exchange.getRequestHeaders().getFirst("X-ElectroCo-Signature"));
            paymentBody.set(new String(exchange.getRequestBody().readAllBytes(),
                    StandardCharsets.UTF_8));
            sendJson(exchange, 200,
                    "{\"transaction_ref\":\"PL-1\",\"meter_id\":\"MTR-1\","
                            + "\"amount_piasters\":35250,\"currency\":\"EGP\","
                            + "\"status\":\"SUCCESS\",\"message\":\"confirmed\"}");
        });
        server.start();

        RestClient restClient = RestClient.create();
        ElectroCoAdapter adapter = new ElectroCoAdapter(
                "http://127.0.0.1:" + server.getAddress().getPort(),
                secret,
                restClient
        );

        BillerAdapter.BillerInquiryResponse inquiry = adapter.inquire(
                new BillerAdapter.BillerInquiryRequest("ELECTROCO", "MTR-1", null)
        );
        assertEquals("MTR-1", inquiry.billerReference());
        assertEquals("Ahmed", inquiry.customerName());
        assertEquals(new BigDecimal("352.50"), inquiry.amount());
        assertNotNull(inquirySignature.get());
        assertEquals(64, inquirySignature.get().length());

        BillerAdapter.BillerPayResponse pay = adapter.pay(new BillerAdapter.BillerPayRequest(
                1L, "PL-1", "ELECTROCO", "MTR-1", new BigDecimal("352.50")
        ));
        assertEquals("SUCCESS", pay.status());
        assertEquals(new BigDecimal("352.50"), pay.amount());
        assertTrue(paymentBody.get().contains("\"transaction_ref\":\"PL-1\""));
        assertTrue(paymentBody.get().contains("\"meter_id\":\"MTR-1\""));
        assertTrue(paymentBody.get().contains("\"amount_piasters\":35250"));
        assertNotNull(paymentSignature.get());
        assertEquals(64, paymentSignature.get().length());

        server.stop(0);
    }

    @Test
    void aquaCoMapsSoapInquiryPaymentStatusAndFault() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ws/water", exchange -> {
            String request = new String(exchange.getRequestBody().readAllBytes(),
                    StandardCharsets.UTF_8);
            if (request.contains("GetWaterBillRequest")) {
                sendXml(exchange, 200, """
                        <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
                          <soap:Body><GetWaterBillResponse>
                            <billId>AQ-1</billId><accountNumber>WTR-1</accountNumber>
                            <subscriberName>Ahmed</subscriberName><amount>145.50</amount>
                            <currency>EGP</currency><status>UNPAID</status>
                          </GetWaterBillResponse></soap:Body>
                        </soap:Envelope>
                        """);
            } else if (request.contains("PayWaterBillRequest")) {
                if (request.contains("500.00")) {
                    sendXml(exchange, 400, """
                            <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
                              <soap:Body><soap:Fault>
                                <faultcode>soap:Client</faultcode>
                                <faultstring>Payment amount exceeds bill amount</faultstring>
                              </soap:Fault></soap:Body>
                            </soap:Envelope>
                            """);
                } else {
                    sendXml(exchange, 200, """
                            <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
                              <soap:Body><PayWaterBillResponse>
                                <paymentRef>PL-WTR-1</paymentRef><billId>AQ-1</billId>
                                <amount>145.50</amount><currency>EGP</currency>
                                <status>PAID</status><message>Water bill paid successfully</message>
                              </PayWaterBillResponse></soap:Body>
                            </soap:Envelope>
                            """);
                }
            } else if (request.contains("PL-UNKNOWN")) {
                sendXml(exchange, 404, """
                        <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
                          <soap:Body><soap:Fault>
                            <faultstring>No payment found</faultstring>
                          </soap:Fault></soap:Body>
                        </soap:Envelope>
                        """);
            } else {
                sendXml(exchange, 200, """
                        <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
                          <soap:Body><GetPaymentStatusResponse>
                            <paymentRef>PL-WTR-1</paymentRef><billId>AQ-1</billId>
                            <status>PAID</status><amount>145.50</amount><currency>EGP</currency>
                          </GetPaymentStatusResponse></soap:Body>
                        </soap:Envelope>
                        """);
            }
        });
        server.start();

        AquaCoAdapter adapter = new AquaCoAdapter(
                "http://127.0.0.1:" + server.getAddress().getPort(),
                RestClient.create()
        );

        BillerAdapter.BillerInquiryResponse inquiry = adapter.inquire(
                new BillerAdapter.BillerInquiryRequest("AQUACO", "WTR-1", null)
        );
        assertEquals("AQ-1", inquiry.billerReference());

        BillerAdapter.BillerPayResponse pay = adapter.pay(new BillerAdapter.BillerPayRequest(
                2L, "PL-WTR-1", "AQUACO", "AQ-1", new BigDecimal("145.50")
        ));
        assertEquals("SUCCESS", pay.status());

        BillerAdapter.BillerPayResponse refused = adapter.pay(new BillerAdapter.BillerPayRequest(
                3L, "PL-WTR-2", "AQUACO", "AQ-1", new BigDecimal("500.00")
        ));
        assertEquals("UNKNOWN", refused.status());
        assertTrue(refused.message().contains("exceeds bill amount"));

        BillerAdapter.BillerPayResponse status = adapter.queryStatus("PL-WTR-1");
        assertEquals("SUCCESS", status.status());
        assertEquals("UNKNOWN", adapter.queryStatus("PL-UNKNOWN").status());

        server.stop(0);
    }

    @Test
    void electroCoUnexpectedStatusAndLookupFailureAreUnknown() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v2/payments", exchange ->
                sendJson(exchange, 200,
                        "{\"transaction_ref\":\"PL-1\",\"status\":\"CANCELLED\"}")
        );
        server.start();

        ElectroCoAdapter adapter = new ElectroCoAdapter(
                "http://127.0.0.1:" + server.getAddress().getPort(),
                "test-electroco-secret",
                RestClient.create()
        );
        assertEquals("UNKNOWN", adapter.queryStatus("PL-1").status());
        server.stop(0);
    }

    @Test
    void electroCoMissingApiSecretIsConfigurationError() {
        ElectroCoAdapter adapter = new ElectroCoAdapter(
                "http://127.0.0.1:1",
                " ",
                RestClient.create()
        );

        assertThrows(IllegalStateException.class, adapter::validateConfiguration);
        assertThrows(IllegalStateException.class, () -> adapter.pay(new BillerAdapter.BillerPayRequest(
                1L, "PL-NO-SECRET", "ELECTROCO", "MTR-1", new BigDecimal("10.00"), "EGP"
        )));
    }

    @Test
    void adaptersTreatMissingOrMismatchedTerminalEchoesAsUnknown() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v2/payments", exchange ->
                sendJson(exchange, 200,
                        "{\"transaction_ref\":\"PL-VERIFY\",\"status\":\"SUCCESS\"}")
        );
        server.createContext("/api/v1/topups", exchange ->
                sendJson(exchange, 200, """
                        {"paymentRef":"PL-VERIFY","phoneNumber":"01099999999",
                         "amount":20.00,"currency":"EGP","status":"SUCCESS"}
                        """)
        );
        server.createContext("/ws/water", exchange -> sendXml(exchange, 200, """
                <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
                  <soap:Body><PayWaterBillResponse>
                    <paymentRef>PL-VERIFY</paymentRef><billId>AQ-VERIFY</billId>
                    <amount>20.00</amount><status>PAID</status>
                  </PayWaterBillResponse></soap:Body>
                </soap:Envelope>
                """));
        server.start();

        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        BillerAdapter.BillerPayRequest request = new BillerAdapter.BillerPayRequest(
                11L, "PL-VERIFY", "ELECTROCO", "MTR-VERIFY",
                new BigDecimal("20.00"), "EGP"
        );
        assertEquals("UNKNOWN", new ElectroCoAdapter(baseUrl, "test-electroco-secret", RestClient.create())
                .pay(request).status());
        assertEquals("UNKNOWN", new TopUpNetAdapter(baseUrl, "test-secret", RestClient.create())
                .pay(new BillerAdapter.BillerPayRequest(
                        12L, "PL-VERIFY", "TOPUPNET", "01012345678",
                        new BigDecimal("20.00"), "EGP"
                )).status());
        assertEquals("UNKNOWN", new AquaCoAdapter(baseUrl, RestClient.create())
                .pay(new BillerAdapter.BillerPayRequest(
                        13L, "PL-VERIFY", "AQUACO", "AQ-VERIFY",
                        new BigDecimal("20.00"), "EGP"
                )).status());

        server.stop(0);
    }

    @Test
    void topUpNetMapsAcceptedAndQueryStatuses() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> receivedRequest = new AtomicReference<>();
        AtomicReference<String> receivedApiKey = new AtomicReference<>();
        server.createContext("/api/v1/topups", exchange -> {
            if (exchange.getRequestMethod().equals("POST")) {
                receivedRequest.set(new String(exchange.getRequestBody().readAllBytes(),
                        StandardCharsets.UTF_8));
                receivedApiKey.set(exchange.getRequestHeaders().getFirst("X-API-Key"));
                sendJson(exchange, 202,
                        "{\"paymentRef\":\"PL-TOP-1\",\"status\":\"PENDING\","
                                + "\"message\":\"accepted\",\"callbackDelivered\":false}");
            } else {
                sendJson(exchange, 200,
                        "{\"paymentRef\":\"PL-TOP-1\",\"status\":\"SUCCESS\","
                                + "\"phoneNumber\":\"01012345678\",\"amount\":50.00,"
                                + "\"currency\":\"EGP\",\"message\":\"completed\","
                                + "\"callbackDelivered\":true}");
            }
        });
        server.start();

        TopUpNetAdapter adapter = new TopUpNetAdapter(
                "http://127.0.0.1:" + server.getAddress().getPort(),
                "test-api-secret",
                RestClient.create()
        );

        BillerAdapter.BillerPayResponse accepted = adapter.pay(new BillerAdapter.BillerPayRequest(
                4L, "PL-TOP-1", "TOPUPNET", "01012345678", new BigDecimal("50.00")
        ));
        assertEquals("ACCEPTED", accepted.status());
        assertEquals("test-api-secret", receivedApiKey.get());
        assertTrue(receivedRequest.get().contains("\"phoneNumber\":\"01012345678\""));
        assertFalse(receivedRequest.get().contains("callbackUrl"));

        BillerAdapter.BillerPayResponse success = adapter.queryStatus("PL-TOP-1");
        assertEquals("SUCCESS", success.status());

        server.stop(0);
    }

    @Test
    void electroCo503AndOtherBillerResponsesRemainIndependent() throws IOException {
        HttpServer electro = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        electro.createContext("/api/v2/payments", exchange ->
                sendJson(exchange, 503, "{\"message\":\"unavailable\"}")
        );
        electro.start();

        ElectroCoAdapter electroAdapter = new ElectroCoAdapter(
                "http://127.0.0.1:" + electro.getAddress().getPort(),
                "test-electroco-secret",
                RestClient.create()
        );
        BillerAdapter.BillerPayResponse electroResult = electroAdapter.pay(new BillerAdapter.BillerPayRequest(
                5L, "PL-503", "ELECTROCO", "MTR-503", new BigDecimal("10.00")
        ));
        assertEquals("UNKNOWN", electroResult.status());

        HttpServer aqua = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        aqua.createContext("/ws/water", exchange -> sendXml(exchange, 200, """
                <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
                  <soap:Body><PayWaterBillResponse>
                    <paymentRef>PL-WTR-OK</paymentRef><billId>AQ-OK</billId>
                    <amount>10.00</amount><currency>EGP</currency><status>PAID</status>
                  </PayWaterBillResponse></soap:Body>
                </soap:Envelope>
                """));
        aqua.start();
        AquaCoAdapter aquaAdapter = new AquaCoAdapter(
                "http://127.0.0.1:" + aqua.getAddress().getPort(),
                RestClient.create()
        );
        assertEquals("SUCCESS", aquaAdapter.pay(new BillerAdapter.BillerPayRequest(
                6L, "PL-WTR-OK", "AQUACO", "AQ-OK", new BigDecimal("10.00")
        )).status());

        electro.stop(0);
        aqua.stop(0);
    }

    @Test
    void factorySupportsTestOnlyGasCoAdapter() {
        BillerAdapter gasCo = new BillerAdapter() {
            @Override
            public String getBillerCode() {
                return "gasco";
            }

            @Override
            public BillerInquiryResponse inquire(BillerInquiryRequest request) {
                return new BillerInquiryResponse(
                        "GASCO", "GAS-1", null, null, "EGP", "UNPAID"
                );
            }

            @Override
            public BillerPayResponse pay(BillerPayRequest request) {
                return new BillerPayResponse("SUCCESS", "GAS-REF-1", "paid");
            }

            @Override
            public BillerPayResponse queryStatus(String paymentRef) {
                return new BillerPayResponse("SUCCESS", paymentRef, "paid");
            }
        };

        BillerAdapterFactory factory = new BillerAdapterFactory(java.util.List.of(gasCo));
        BillerGateway gateway = new BillerGatewayImpl(factory);
        BillerAdapter.BillerPayResponse response = gateway.pay(new BillerAdapter.BillerPayRequest(
                7L, "GAS-PAY-1", "GASCO", "GAS-METER-1", new BigDecimal("25.00")
        ));

        assertEquals("SUCCESS", response.status());
        assertEquals("GAS-REF-1", response.billerReference());
        assertNotNull(factory.getAdapter("  gasco "));
    }

    @Test
    void submit409AndAmbiguousClientErrorsRemainUnknown() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger calls = new AtomicInteger();
        server.createContext("/api/v2/payments", exchange ->
                sendJson(exchange, calls.incrementAndGet() == 1 ? 409 : 422,
                        "{\"message\":\"request outcome is ambiguous\"}")
        );
        server.createContext("/api/v1/topups", exchange ->
                sendJson(exchange, 409, "{\"message\":\"duplicate reference\"}")
        );
        server.createContext("/ws/water", exchange -> sendXml(exchange, 409, """
                <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
                  <soap:Body><soap:Fault>
                    <faultcode>soap:Client</faultcode><faultstring>Payment reference conflict</faultstring>
                  </soap:Fault></soap:Body>
                </soap:Envelope>
                """));
        server.start();

        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        ElectroCoAdapter adapter = new ElectroCoAdapter(
                baseUrl,
                "test-electroco-secret",
                RestClient.create()
        );
        BillerAdapter.BillerPayRequest request = new BillerAdapter.BillerPayRequest(
                8L, "PL-CONFLICT", "ELECTROCO", "MTR-8", new BigDecimal("20.00"), "EGP"
        );
        assertEquals("UNKNOWN", adapter.pay(request).status());
        assertEquals("UNKNOWN", adapter.pay(request).status());
        assertEquals("UNKNOWN", new TopUpNetAdapter(baseUrl, "test-secret", RestClient.create())
                .pay(new BillerAdapter.BillerPayRequest(
                        14L, "PL-CONFLICT", "TOPUPNET", "01012345678",
                        new BigDecimal("20.00"), "EGP"
                )).status());
        assertEquals("UNKNOWN", new AquaCoAdapter(baseUrl, RestClient.create())
                .pay(new BillerAdapter.BillerPayRequest(
                        15L, "PL-CONFLICT", "AQUACO", "AQ-15",
                        new BigDecimal("20.00"), "EGP"
                )).status());
        server.stop(0);
    }

    @Test
    void topUpNetMissingApiSecretIsConfigurationError() {
        TopUpNetAdapter adapter = new TopUpNetAdapter(
                "http://127.0.0.1:1",
                " ",
                RestClient.create()
        );
        assertThrows(IllegalStateException.class, () -> adapter.pay(
                new BillerAdapter.BillerPayRequest(
                        9L, "PL-NO-KEY", "TOPUPNET", "01012345678",
                        new BigDecimal("20.00"), "EGP"
                )
        ));
    }

    @Test
    void aquaCoIgnoresNestedResponseOperationOutsideSoapBody() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ws/water", exchange -> sendXml(exchange, 200, """
                <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
                  <soap:Body><wrapper><PayWaterBillResponse>
                    <paymentRef>PL-NESTED</paymentRef><billId>AQ-1</billId>
                    <amount>10.00</amount><currency>EGP</currency><status>PAID</status>
                  </PayWaterBillResponse></wrapper></soap:Body>
                </soap:Envelope>
                """));
        server.start();

        AquaCoAdapter adapter = new AquaCoAdapter(
                "http://127.0.0.1:" + server.getAddress().getPort(),
                RestClient.create()
        );
        assertEquals("UNKNOWN", adapter.pay(new BillerAdapter.BillerPayRequest(
                10L, "PL-NESTED", "AQUACO", "AQ-1", new BigDecimal("10.00"), "EGP"
        )).status());
        server.stop(0);
    }

    @Test
    void aquaCoRejectionEchoingAForeignReferenceStaysUnknown() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ws/water", exchange -> sendXml(exchange, 400, """
                <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
                  <soap:Body><PayWaterBillResponse>
                    <paymentRef>PL-SOMEONE-ELSE</paymentRef><billId>AQ-1</billId>
                    <amount>20.00</amount><currency>EGP</currency><status>REJECTED</status>
                    <message>insufficient balance</message>
                  </PayWaterBillResponse></soap:Body>
                </soap:Envelope>
                """));
        server.start();

        AquaCoAdapter adapter = new AquaCoAdapter(
                "http://127.0.0.1:" + server.getAddress().getPort(),
                RestClient.create()
        );
        BillerAdapter.BillerPayResponse response = adapter.pay(new BillerAdapter.BillerPayRequest(
                16L, "PL-OURS", "AQUACO", "AQ-1", new BigDecimal("20.00"), "EGP"
        ));

        assertEquals("UNKNOWN", response.status());
        server.stop(0);
    }

    @Test
    void aquaCoRejectionEchoingOurOwnPaymentFailsIt() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ws/water", exchange -> sendXml(exchange, 400, """
                <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
                  <soap:Body><PayWaterBillResponse>
                    <paymentRef>PL-OURS</paymentRef><billId>AQ-1</billId>
                    <amount>20.00</amount><currency>EGP</currency><status>REJECTED</status>
                    <message>insufficient balance</message>
                  </PayWaterBillResponse></soap:Body>
                </soap:Envelope>
                """));
        server.start();

        AquaCoAdapter adapter = new AquaCoAdapter(
                "http://127.0.0.1:" + server.getAddress().getPort(),
                RestClient.create()
        );
        BillerAdapter.BillerPayResponse response = adapter.pay(new BillerAdapter.BillerPayRequest(
                17L, "PL-OURS", "AQUACO", "AQ-1", new BigDecimal("20.00"), "EGP"
        ));

        assertEquals("FAILED", response.status());
        assertEquals("PL-OURS", response.billerReference());
        server.stop(0);
    }

    @Test
    void topUpNetSuccessWithoutCallbackFlagIsVerifiedAndTerminal() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/topups", exchange -> sendJson(exchange, 200, """
                {"paymentRef":"PL-NO-FLAG","phoneNumber":"01012345678","operator":"VODAFONE",
                 "amount":50.00,"currency":"EGP","status":"SUCCESS","message":"accepted"}
                """));
        server.start();

        TopUpNetAdapter adapter = new TopUpNetAdapter(
                "http://127.0.0.1:" + server.getAddress().getPort(),
                "test-secret",
                RestClient.create()
        );
        BillerAdapter.BillerPayResponse response = adapter.pay(new BillerAdapter.BillerPayRequest(
                18L, "PL-NO-FLAG", "TOPUPNET", "01012345678", new BigDecimal("50.00"), "EGP"
        ));

        assertEquals("SUCCESS", response.status());
        assertEquals("PL-NO-FLAG", response.billerReference());
        server.stop(0);
    }

    private static void sendJson(
            com.sun.net.httpserver.HttpExchange exchange,
            int status,
            String body
    ) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static void sendXml(
            com.sun.net.httpserver.HttpExchange exchange,
            int status,
            String body
    ) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/xml");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
