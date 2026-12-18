package com.paylink.paylink_backend.biller.service;

import com.paylink.paylink_backend.biller.dtos.BillInquiryException;
import com.paylink.paylink_backend.biller.dtos.BillInquiryRequest;
import com.paylink.paylink_backend.biller.dtos.BillInquiryResponse;
import com.paylink.paylink_backend.biller.services.BillInquiryService;
import com.paylink.paylink_backend.common.entity.Biller;
import com.paylink.paylink_backend.common.entity.BillerService;
import com.paylink.paylink_backend.common.entity.FeeRule;
import com.paylink.paylink_backend.common.entity.Promotion;
import com.paylink.paylink_backend.common.entity.ServiceInputField;
import com.paylink.paylink_backend.common.repository.BillerRepository;
import com.paylink.paylink_backend.common.repository.BillerServiceRepository;
import com.paylink.paylink_backend.common.repository.PromotionRepository;
import com.paylink.paylink_backend.fee.FeeBreakdown;
import com.paylink.paylink_backend.fee.FeeService;
import com.paylink.paylink_backend.integration.BillerAdapter.BillerInquiryRequest;
import com.paylink.paylink_backend.integration.BillerAdapter.BillerInquiryResponse;
import com.paylink.paylink_backend.integration.BillerGateway;
import com.paylink.paylink_backend.integration.UnsupportedBillerException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BillerInquiryServiceTest {

    private static final int ELECTRO_ID = 1;
    private static final int SERVICE_ID = 10;
    private static final int METER_FIELD_ID = 100;

    @Mock BillerRepository billerRepository;
    @Mock BillerServiceRepository billerServiceRepository;
    @Mock PromotionRepository promotionRepository;
    @Mock BillerGateway billerGateway;
    @Mock FeeService feeService;
    @Mock PlatformTransactionManager transactionManager;

    private BillInquiryService service;

    @BeforeEach
    void setUp() {
        service = new BillInquiryService(
                billerRepository, billerServiceRepository, promotionRepository,
                billerGateway, feeService, transactionManager, 300);
    }

    // ------------------------------------------------------------ happy path

    @Test
    void happyPath_withoutPromotion_returnsBillFeeAndTotal() {
        stubElectro(true, true);
        stubBill("150.50", "OK");
        noPromotion();
        when(feeService.calculateFee(any(FeeRule.class), any(BigDecimal.class)))
                .thenReturn(new FeeBreakdown(
                        new BigDecimal("150.50"), new BigDecimal("5.00"), new BigDecimal("155.50")));

        BillInquiryResponse_ r = call(validElectroRequest());

        assertEquals(0, new BigDecimal("150.50").compareTo(r.res.billAmount()));
        assertEquals(0, new BigDecimal("5.00").compareTo(r.res.feeAmount()));
        assertEquals(0, new BigDecimal("155.50").compareTo(r.res.totalAmount()));
        assertFalse(r.res.promotionApplied());

        ArgumentCaptor<BillerInquiryRequest> captor = ArgumentCaptor.forClass(BillerInquiryRequest.class);
        verify(billerGateway).inquire(captor.capture());
        assertEquals("ELECTROCO", captor.getValue().billerCode());
        assertEquals("1234567890", captor.getValue().customerReference());
    }

    @Test
    void happyPath_withActivePromotion_feeIsZero() {
        stubElectro(true, true);
        stubBill("150.50", "OK");
        when(promotionRepository
                .findFirstByBiller_IdAndIsEnabledTrueAndStartsAtLessThanEqualAndEndsAtGreaterThanEqual(
                        eq(ELECTRO_ID), any(Instant.class), any(Instant.class)))
                .thenReturn(Optional.of(new Promotion()));

        BillInquiryResponse_ r = call(validElectroRequest());

        assertEquals(0, BigDecimal.ZERO.compareTo(r.res.feeAmount()));
        assertEquals(0, new BigDecimal("150.50").compareTo(r.res.totalAmount()));
        assertTrue(r.res.promotionApplied());
        verifyNoInteractions(feeService);
    }

    @Test
    void topUpNet_withAmount_succeeds() {
        Biller biller = biller(3, "TOPUPNET", "API", true);
        ServiceInputField phone = field(300, "phone_number", true, null);
        BillerService svc = billerService(30, biller, true, phone);
        when(billerRepository.findById(3)).thenReturn(Optional.of(biller));
        when(billerServiceRepository.findById(30)).thenReturn(Optional.of(svc));
        when(billerGateway.inquire(any())).thenReturn(new BillerInquiryResponse(
                "TOPUPNET", "01012345678", null, new BigDecimal("50"), "EGP", "ACCEPTED"));
        noPromotion();
        when(feeService.calculateFee(any(FeeRule.class), any(BigDecimal.class)))
                .thenReturn(new FeeBreakdown(
                        new BigDecimal("50.00"), new BigDecimal("1.00"), new BigDecimal("51.00")));

        BillInquiryResponse res = service.inquire(new BillInquiryRequest(
                3, 30, Map.of(300, "01012345678"), new BigDecimal("50")));

        assertEquals(0, new BigDecimal("51.00").compareTo(res.totalAmount()));
    }

    // ------------------------------------------------- invalid / missing input

    @Test
    void missingRequiredField_returns400_andNeverCallsAdapter() {
        stubElectro(true, true);

        assertStatus(HttpStatus.BAD_REQUEST,
                () -> service.inquire(new BillInquiryRequest(ELECTRO_ID, SERVICE_ID, Map.of(), null)));
        verifyNoInteractions(billerGateway);
    }

    @Test
    void nullInputValues_returns400() {
        stubElectro(true, true);

        assertStatus(HttpStatus.BAD_REQUEST,
                () -> service.inquire(new BillInquiryRequest(ELECTRO_ID, SERVICE_ID, null, null)));
        verifyNoInteractions(billerGateway);
    }

    @Test
    void invalidPattern_returns400_andNeverCallsAdapter() {
        stubElectro(true, true);

        assertStatus(HttpStatus.BAD_REQUEST, () -> service.inquire(new BillInquiryRequest(
                ELECTRO_ID, SERVICE_ID, Map.of(METER_FIELD_ID, "abc"), null)));
        verifyNoInteractions(billerGateway);
    }

    @Test
    void unknownInputField_returns400() {
        stubElectro(true, true);

        assertStatus(HttpStatus.BAD_REQUEST, () -> service.inquire(new BillInquiryRequest(
                ELECTRO_ID, SERVICE_ID, Map.of(METER_FIELD_ID, "1234567890", 999, "x"), null)));
        verifyNoInteractions(billerGateway);
    }

    @Test
    void topUpNet_withoutAmount_returns400() {
        Biller biller = biller(3, "TOPUPNET", "API", true);
        BillerService svc = billerService(30, biller, true, field(300, "phone_number", true, null));
        when(billerRepository.findById(3)).thenReturn(Optional.of(biller));
        when(billerServiceRepository.findById(30)).thenReturn(Optional.of(svc));

        assertStatus(HttpStatus.BAD_REQUEST, () -> service.inquire(new BillInquiryRequest(
                3, 30, Map.of(300, "01012345678"), null)));
        verifyNoInteractions(billerGateway);
    }

    @Test
    void topUpNet_invalidPhone_returns400() {
        Biller biller = biller(3, "TOPUPNET", "API", true);
        BillerService svc = billerService(30, biller, true, field(300, "phone_number", true, null));
        when(billerRepository.findById(3)).thenReturn(Optional.of(biller));
        when(billerServiceRepository.findById(30)).thenReturn(Optional.of(svc));

        assertStatus(HttpStatus.BAD_REQUEST, () -> service.inquire(new BillInquiryRequest(
                3, 30, Map.of(300, "12345"), new BigDecimal("50"))));
        verifyNoInteractions(billerGateway);
    }

    @Test
    void billerNotFound_returns404() {
        when(billerRepository.findById(ELECTRO_ID)).thenReturn(Optional.empty());

        assertStatus(HttpStatus.NOT_FOUND, () -> service.inquire(validElectroRequest()));
        verifyNoInteractions(billerGateway);
    }

    @Test
    void serviceNotFound_returns404() {
        when(billerRepository.findById(ELECTRO_ID))
                .thenReturn(Optional.of(biller(ELECTRO_ID, "ELECTROCO", "API", true)));
        when(billerServiceRepository.findById(SERVICE_ID)).thenReturn(Optional.empty());

        assertStatus(HttpStatus.NOT_FOUND, () -> service.inquire(validElectroRequest()));
        verifyNoInteractions(billerGateway);
    }

    @Test
    void serviceBelongsToAnotherBiller_returns400() {
        Biller selected = biller(ELECTRO_ID, "ELECTROCO", "API", true);
        Biller other = biller(2, "AQUACO", "API", true);
        BillerService svc = billerService(SERVICE_ID, other, true, meterField());
        when(billerRepository.findById(ELECTRO_ID)).thenReturn(Optional.of(selected));
        when(billerServiceRepository.findById(SERVICE_ID)).thenReturn(Optional.of(svc));

        assertStatus(HttpStatus.BAD_REQUEST, () -> service.inquire(validElectroRequest()));
        verifyNoInteractions(billerGateway);
    }

    // ----------------------------------------------------- inactive / batch

    @Test
    void inactiveBiller_returns422() {
        stubElectro(false, true);

        assertStatus(HttpStatus.UNPROCESSABLE_ENTITY, () -> service.inquire(validElectroRequest()));
        verifyNoInteractions(billerGateway);
    }

    @Test
    void inactiveService_returns422() {
        stubElectro(true, false);

        assertStatus(HttpStatus.UNPROCESSABLE_ENTITY, () -> service.inquire(validElectroRequest()));
        verifyNoInteractions(billerGateway);
    }

    @Test
    void batchBiller_BATCH_CSV_isRejectedWithClearMessage() {
        Biller netco = biller(4, "NETCO", "BATCH_CSV", true);
        BillerService svc = billerService(40, netco, true, field(400, "account", true, null));
        when(billerRepository.findById(4)).thenReturn(Optional.of(netco));
        when(billerServiceRepository.findById(40)).thenReturn(Optional.of(svc));

        BillInquiryException ex = assertThrows(BillInquiryException.class, () ->
                service.inquire(new BillInquiryRequest(4, 40, Map.of(400, "123"), null)));

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, ex.getStatus());
        assertTrue(ex.getMessage().contains("batch-only"));
        verifyNoInteractions(billerGateway);
    }

    // ------------------------------------------------- biller failure/timeout

    @Test
    void billerTimeout_returns504() {
        stubElectro(true, true);
        when(billerGateway.inquire(any())).thenAnswer(inv -> {
            Thread.sleep(3000);
            return null;
        });

        assertStatus(HttpStatus.GATEWAY_TIMEOUT, () -> service.inquire(validElectroRequest()));
        verifyNoInteractions(feeService);
    }

    @Test
    void adapterThrows_returns502() {
        stubElectro(true, true);
        when(billerGateway.inquire(any())).thenThrow(new RuntimeException("boom"));

        assertStatus(HttpStatus.BAD_GATEWAY, () -> service.inquire(validElectroRequest()));
    }

    @Test
    void unsupportedBiller_returns422() {
        stubElectro(true, true);
        when(billerGateway.inquire(any())).thenThrow(new UnsupportedBillerException("ELECTROCO"));

        assertStatus(HttpStatus.UNPROCESSABLE_ENTITY, () -> service.inquire(validElectroRequest()));
    }

    @Test
    void billerRejectsInquiry_returns422() {
        stubElectro(true, true);
        when(billerGateway.inquire(any())).thenReturn(new BillerInquiryResponse(
                "ELECTROCO", null, null, null, "EGP", "FAILED:Bill not found"));

        BillInquiryException ex = assertThrows(BillInquiryException.class,
                () -> service.inquire(validElectroRequest()));
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, ex.getStatus());
    }

    @Test
    void billerUnknownStatus_returns502() {
        stubElectro(true, true);
        when(billerGateway.inquire(any())).thenReturn(new BillerInquiryResponse(
                "ELECTROCO", null, null, null, "EGP", "UNKNOWN:HTTP 500"));

        assertStatus(HttpStatus.BAD_GATEWAY, () -> service.inquire(validElectroRequest()));
    }

    @Test
    void zeroOutstandingAmount_returns422() {
        stubElectro(true, true);
        stubBill("0.00", "OK");

        assertStatus(HttpStatus.UNPROCESSABLE_ENTITY, () -> service.inquire(validElectroRequest()));
    }

    // ----------------------------------------------------------------- helpers

    /** Small holder to keep the happy-path assertions readable. */
    private record BillInquiryResponse_(BillInquiryResponse res) {}

    private BillInquiryResponse_ call(BillInquiryRequest request) {
        return new BillInquiryResponse_(service.inquire(request));
    }

    private void assertStatus(HttpStatus expected, org.junit.jupiter.api.function.Executable action) {
        BillInquiryException ex = assertThrows(BillInquiryException.class, action);
        assertEquals(expected, ex.getStatus());
    }

    private BillInquiryRequest validElectroRequest() {
        return new BillInquiryRequest(
                ELECTRO_ID, SERVICE_ID, Map.of(METER_FIELD_ID, "1234567890"), null);
    }

    private void stubElectro(boolean billerActive, boolean serviceActive) {
        Biller biller = biller(ELECTRO_ID, "ELECTROCO", "API", billerActive);
        BillerService svc = billerService(SERVICE_ID, biller, serviceActive, meterField());
        when(billerRepository.findById(ELECTRO_ID)).thenReturn(Optional.of(biller));
        when(billerServiceRepository.findById(SERVICE_ID)).thenReturn(Optional.of(svc));
    }

    private void stubBill(String amount, String status) {
        when(billerGateway.inquire(any())).thenReturn(new BillerInquiryResponse(
                "ELECTROCO", "1234567890", "Ahmed Ali", new BigDecimal(amount), "EGP", status));
    }

    private void noPromotion() {
        when(promotionRepository
                .findFirstByBiller_IdAndIsEnabledTrueAndStartsAtLessThanEqualAndEndsAtGreaterThanEqual(
                        any(), any(Instant.class), any(Instant.class)))
                .thenReturn(Optional.empty());
    }

    private ServiceInputField meterField() {
        return field(METER_FIELD_ID, "meter_number", true, "^[0-9]{6,12}$");
    }

    private Biller biller(int id, String code, String integrationType, boolean active) {
        Biller b = new Biller();
        b.setId(id);
        b.setCode(code);
        b.setName(code);
        b.setIntegrationType(integrationType);
        b.setIsActive(active);
        return b;
    }

    private BillerService billerService(int id, Biller biller, boolean active, ServiceInputField... fields) {
        BillerService s = new BillerService();
        s.setId(id);
        s.setBiller(biller);
        s.setIsActive(active);
        s.setFeeRule(new FeeRule());
        s.setInputFields(List.of(fields));
        return s;
    }

    private ServiceInputField field(int id, String key, boolean required, String pattern) {
        ServiceInputField f = new ServiceInputField();
        f.setId(id);
        f.setFieldKey(key);
        f.setLabel(key);
        f.setIsRequired(required);
        f.setIsActive(true);
        f.setValidationPattern(pattern);
        return f;
    }
}