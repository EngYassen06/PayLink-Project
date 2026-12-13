package com.paylink.mocks.aquaco;

import com.paylink.mocks.aquaco.config.SimulationConfig;
import com.paylink.mocks.aquaco.config.SimulationConfig.FailureMode;
import com.paylink.mocks.aquaco.repositories.WaterBillRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AquaIntegrationTests {

    @LocalServerPort
    private int port;

    @Autowired
    private WaterBillRepository repository;

    @Autowired
    private SimulationConfig simulationConfig;

    private RestClient client;

    @BeforeEach
    void setUp() {
        repository.seed();
        simulationConfig.reset();
        client = RestClient.create("http://localhost:" + port);
    }

    @Test
    void testSoapInquiryAndPaymentWithDelayAndValidation() {
        String inquiryXml = """
                <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
                   <soap:Body>
                      <GetWaterBillRequest>
                         <accountNumber>WTR-1001</accountNumber>
                      </GetWaterBillRequest>
                   </soap:Body>
                </soap:Envelope>
                """;

        long start = System.currentTimeMillis();
        String inquiryRes = client.post()
                .uri("/ws/water")
                .contentType(MediaType.TEXT_XML)
                .body(inquiryXml)
                .retrieve()
                .body(String.class);
        long elapsed = System.currentTimeMillis() - start;

        assertNotNull(inquiryRes);
        assertTrue(inquiryRes.contains("<billId>AQ-BILL-001</billId>"));
        assertTrue(elapsed >= 1900, "Expected natural delay between 2-4 seconds");

        // تسريع باقي التيست
        simulationConfig.setDelayMs(0L);

        // رفض المبلغ الأكبر من قيمة الفاتورة
        String overpaymentXml = """
                <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
                   <soap:Body>
                      <PayWaterBillRequest>
                         <billId>AQ-BILL-001</billId>
                         <paymentRef>PL-WTR-OVER</paymentRef>
                         <amount>500.00</amount>
                      </PayWaterBillRequest>
                   </soap:Body>
                </soap:Envelope>
                """;
        HttpClientErrorException overEx = assertThrows(HttpClientErrorException.class, () ->
                client.post().uri("/ws/water").contentType(MediaType.TEXT_XML).body(overpaymentXml).retrieve().toBodilessEntity()
        );
        assertEquals(HttpStatus.BAD_REQUEST, overEx.getStatusCode());

        // دفع صحيح
        String payXml = """
                <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
                   <soap:Body>
                      <PayWaterBillRequest>
                         <billId>AQ-BILL-001</billId>
                         <paymentRef>PL-WTR-001</paymentRef>
                         <amount>145.50</amount>
                      </PayWaterBillRequest>
                   </soap:Body>
                </soap:Envelope>
                """;
        String payRes = client.post()
                .uri("/ws/water")
                .contentType(MediaType.TEXT_XML)
                .body(payXml)
                .retrieve()
                .body(String.class);
        assertNotNull(payRes);
        assertTrue(payRes.contains("<status>PAID</status>"));

        // Idempotency بنفس المرجع
        String idempotentRes = client.post()
                .uri("/ws/water")
                .contentType(MediaType.TEXT_XML)
                .body(payXml)
                .retrieve()
                .body(String.class);
        assertTrue(idempotentRes.contains("<status>PAID</status>"));
    }

    @Test
    void testPaymentRefCannotBeReusedAcrossBills() {
        simulationConfig.setDelayMs(0L);
        String payXml = """
                <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
                   <soap:Body>
                      <PayWaterBillRequest>
                         <billId>AQ-BILL-001</billId>
                         <paymentRef>PL-SHARED-REF</paymentRef>
                         <amount>145.50</amount>
                      </PayWaterBillRequest>
                   </soap:Body>
                </soap:Envelope>
                """;
        client.post().uri("/ws/water").contentType(MediaType.TEXT_XML).body(payXml).retrieve().toBodilessEntity();

        String conflictXml = payXml.replace("AQ-BILL-001", "AQ-BILL-002").replace("145.50", "98.00");
        HttpClientErrorException ex = assertThrows(HttpClientErrorException.class, () ->
                client.post().uri("/ws/water").contentType(MediaType.TEXT_XML).body(conflictXml).retrieve().toBodilessEntity()
        );
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    void testGetPaymentStatusAndInquiryPaymentRef() {
        simulationConfig.setDelayMs(0L);
        String payXml = """
                <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
                   <soap:Body>
                      <PayWaterBillRequest>
                         <billId>AQ-BILL-001</billId>
                         <paymentRef>PL-WTR-STATUS</paymentRef>
                         <amount>145.50</amount>
                      </PayWaterBillRequest>
                   </soap:Body>
                </soap:Envelope>
                """;
        client.post().uri("/ws/water").contentType(MediaType.TEXT_XML).body(payXml).retrieve().toBodilessEntity();

        String statusXml = """
                <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
                   <soap:Body>
                      <GetPaymentStatusRequest>
                         <paymentRef>PL-WTR-STATUS</paymentRef>
                      </GetPaymentStatusRequest>
                   </soap:Body>
                </soap:Envelope>
                """;
        String status = client.post().uri("/ws/water").contentType(MediaType.TEXT_XML).body(statusXml).retrieve().body(String.class);
        assertTrue(status.contains("<paymentRef>PL-WTR-STATUS</paymentRef>"));
        assertTrue(status.contains("<billId>AQ-BILL-001</billId>"));
        assertTrue(status.contains("<status>PAID</status>"));
        assertTrue(status.contains("<paidAt>"));

        String unknownStatus = statusXml.replace("PL-WTR-STATUS", "UNKNOWN-REF");
        HttpClientErrorException notFound = assertThrows(HttpClientErrorException.class, () ->
                client.post().uri("/ws/water").contentType(MediaType.TEXT_XML).body(unknownStatus).retrieve().toBodilessEntity()
        );
        assertEquals(HttpStatus.NOT_FOUND, notFound.getStatusCode());

        String inquiryXml = """
                <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
                   <soap:Body>
                      <GetWaterBillRequest>
                         <accountNumber>WTR-1001</accountNumber>
                      </GetWaterBillRequest>
                   </soap:Body>
                </soap:Envelope>
                """;
        String inquiry = client.post().uri("/ws/water").contentType(MediaType.TEXT_XML).body(inquiryXml).retrieve().body(String.class);
        assertTrue(inquiry.contains("<paymentRef>PL-WTR-STATUS</paymentRef>"));
    }

    @Test
    void testAlwaysFailMode() {
        simulationConfig.setDelayMs(0L);
        simulationConfig.setFailureMode(FailureMode.ALWAYS_FAIL);

        String inquiryXml = """
                <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
                   <soap:Body>
                      <GetWaterBillRequest>
                         <accountNumber>WTR-1001</accountNumber>
                      </GetWaterBillRequest>
                   </soap:Body>
                </soap:Envelope>
                """;

        HttpServerErrorException ex = assertThrows(HttpServerErrorException.class, () ->
                client.post().uri("/ws/water").contentType(MediaType.TEXT_XML).body(inquiryXml).retrieve().toBodilessEntity()
        );
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatusCode());
    }
}