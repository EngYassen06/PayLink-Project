package com.paylink.paylink_backend.biller.service;

import com.paylink.paylink_backend.audit.AuditService;
import com.paylink.paylink_backend.biller.dtos.BillerDto;
import com.paylink.paylink_backend.biller.dtos.BillerServiceResponse;
import com.paylink.paylink_backend.biller.dtos.CreateBillerRequest;
import com.paylink.paylink_backend.biller.dtos.CreateBillerServiceRequest;
import com.paylink.paylink_backend.biller.dtos.UpdateServiceStatusRequest;
import com.paylink.paylink_backend.biller.mappers.BillerDtoMapper;
import com.paylink.paylink_backend.biller.mappers.BillerServiceMapper;
import com.paylink.paylink_backend.biller.services.BillerService;
import com.paylink.paylink_backend.common.entity.Biller;
import com.paylink.paylink_backend.common.entity.FeeRule;
import com.paylink.paylink_backend.common.exception.DuplicateResourceException;
import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
import com.paylink.paylink_backend.common.repository.BillerRepository;
import com.paylink.paylink_backend.common.repository.BillerServiceRepository;
import com.paylink.paylink_backend.common.repository.FeeRuleRepository;
import com.paylink.paylink_backend.common.entity.User;
import org.junit.jupiter.api.AfterEach;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import com.paylink.paylink_backend.common.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BillerServiceTest {

    @Mock
    private BillerRepository billerRepository;

    @Mock
    private BillerDtoMapper billerDtoMapper;

    @Mock
    private BillerServiceMapper billerServiceMapper;

    @Mock
    private BillerServiceRepository billerServiceRepository;

    @Mock
    private FeeRuleRepository feeRuleRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private AuditService auditService;

    private BillerService billerService;

    @BeforeEach
    void setUp() {
        billerService = new BillerService(
                billerDtoMapper,
                billerRepository,
                billerServiceMapper,
                billerServiceRepository,
                feeRuleRepository,
                userRepository,
                auditService
        );

        User admin = new User();
        admin.setUserId(1);
        admin.setEmail("admin@paylink.local");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("admin@paylink.local", null, List.of())
        );
        lenient().when(userRepository.findByEmail("admin@paylink.local"))
                .thenReturn(Optional.of(admin));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private CreateBillerRequest createRequest(String code) {
        return new CreateBillerRequest(
                "Test Biller",
                code,
                "REST_JSON",
                30,
                60
        );
    }

    private Biller createBiller(Integer id, String code, boolean active) {
        Biller biller = new Biller();
        biller.setId(id);
        biller.setCode(code);
        biller.setName("Test Biller");
        biller.setIntegrationType("REST_JSON");
        biller.setIsActive(active);
        biller.setTimeoutSeconds(30);
        biller.setCallbackWaitSeconds(60);
        return biller;
    }

    // CREATE BILLER

    @Test
    void shouldCreateBillerSuccessfully() {
        CreateBillerRequest request = createRequest(" test_code ");

        Biller mappedBiller = createBiller(null, "test_code", false);
        BillerDto expectedResponse = org.mockito.Mockito.mock(BillerDto.class);

        when(billerRepository.existsByCodeIgnoreCase("TEST_CODE"))
                .thenReturn(false);

        when(billerDtoMapper.toEntity(request))
                .thenReturn(mappedBiller);

        when(billerRepository.save(any(Biller.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        when(billerDtoMapper.toDto(mappedBiller))
                .thenReturn(expectedResponse);

        BillerDto response = billerService.createBiller(request);

        assertNotNull(response);
        assertEquals(expectedResponse, response);

        verify(billerRepository).existsByCodeIgnoreCase("TEST_CODE");
        verify(billerDtoMapper).toEntity(request);
        verify(billerRepository).save(mappedBiller);
        verify(billerDtoMapper).toDto(mappedBiller);
    }

    @Test
    void shouldRejectDuplicateBillerCode() {
        CreateBillerRequest request = createRequest("DUPLICATE");

        when(billerRepository.existsByCodeIgnoreCase("DUPLICATE"))
                .thenReturn(true);

        assertThrows(
                DuplicateResourceException.class,
                () -> billerService.createBiller(request)
        );

        verify(billerRepository, never()).save(any(Biller.class));
    }

    @Test
    void shouldCreateBillerServiceWithLinkedBillerAndFeeRule() {
        Biller biller = createBiller(1, "ELECTROCO", true);
        FeeRule feeRule = new FeeRule();
        feeRule.setId(1);
        CreateBillerServiceRequest request = new CreateBillerServiceRequest(
                " electricity ",
                " Electricity Payment ",
                " ELECTRICITY ",
                new BigDecimal("10.00"),
                new BigDecimal("5000.00"),
                1
        );

        when(billerRepository.findById(1)).thenReturn(Optional.of(biller));
        when(billerServiceRepository.existsByBiller_IdAndCodeIgnoreCase(1, "ELECTRICITY"))
                .thenReturn(false);
        when(feeRuleRepository.findById(1)).thenReturn(Optional.of(feeRule));
        when(billerServiceRepository.save(any(com.paylink.paylink_backend.common.entity.BillerService.class)))
                .thenAnswer(invocation -> {
                    com.paylink.paylink_backend.common.entity.BillerService service =
                            invocation.getArgument(0);
                    service.setId(10);
                    return service;
                });

        BillerServiceResponse response = billerService.createBillerService(1, request);

        assertEquals(new BillerServiceResponse(
                10,
                "ELECTRICITY",
                "Electricity Payment",
                "ELECTRICITY",
                new BigDecimal("10.00"),
                new BigDecimal("5000.00"),
                false
        ), response);

        ArgumentCaptor<com.paylink.paylink_backend.common.entity.BillerService> serviceCaptor =
                ArgumentCaptor.forClass(com.paylink.paylink_backend.common.entity.BillerService.class);
        verify(billerServiceRepository).save(serviceCaptor.capture());
        assertEquals(biller, serviceCaptor.getValue().getBiller());
        assertEquals(feeRule, serviceCaptor.getValue().getFeeRule());
    }

    @Test
    void shouldActivateBillerService() {
        com.paylink.paylink_backend.common.entity.BillerService service = createService(10, true);
        when(billerServiceRepository.findById(10)).thenReturn(Optional.of(service));
        when(billerServiceRepository.save(service)).thenReturn(service);

        BillerServiceResponse response = billerService.updateBillerServiceStatus(
                1,
                10,
                new UpdateServiceStatusRequest(true)
        );

        assertTrue(service.getIsActive());
        assertTrue(response.isActive());
        verify(billerServiceRepository).save(service);
    }

    @Test
    void shouldDeactivateBillerService() {
        com.paylink.paylink_backend.common.entity.BillerService service = createService(10, true);
        when(billerServiceRepository.findById(10)).thenReturn(Optional.of(service));
        when(billerServiceRepository.save(service)).thenReturn(service);

        BillerServiceResponse response = billerService.updateBillerServiceStatus(
                1,
                10,
                new UpdateServiceStatusRequest(false)
        );

        assertFalse(service.getIsActive());
        assertFalse(response.isActive());
        verify(billerServiceRepository).save(service);
    }

    private com.paylink.paylink_backend.common.entity.BillerService createService(
            Integer serviceId,
            boolean isActive
    ) {
        com.paylink.paylink_backend.common.entity.BillerService service =
                new com.paylink.paylink_backend.common.entity.BillerService();
        service.setId(serviceId);
        service.setBiller(createBiller(1, "ELECTROCO", true));
        service.setCode("ELECTRICITY");
        service.setName("Electricity Payment");
        service.setCategory("ELECTRICITY");
        service.setMinAmount(new BigDecimal("10.00"));
        service.setMaxAmount(new BigDecimal("5000.00"));
        service.setIsActive(isActive);
        return service;
    }

    // GET ALL BILLERS

    @Test
    void shouldReturnAllBillers() {
        Biller first = createBiller(1, "BILLER_1", true);
        Biller second = createBiller(2, "BILLER_2", false);

        when(billerRepository.findAll())
                .thenReturn(List.of(first, second));

        List<BillerDto> response = billerService.getAllBillers();

        assertNotNull(response);
        assertEquals(2, response.size());

        verify(billerDtoMapper).toDto(first);
        verify(billerDtoMapper).toDto(second);
    }

    // UPDATE BILLER STATUS

    @Test
    void shouldUpdateBillerStatus() {
        Biller biller = createBiller(1, "TEST", true);
        BillerDto expectedResponse = org.mockito.Mockito.mock(BillerDto.class);

        when(billerRepository.findById(1))
                .thenReturn(Optional.of(biller));

        when(billerRepository.save(biller))
                .thenReturn(biller);

        when(billerDtoMapper.toDto(biller))
                .thenReturn(expectedResponse);

        BillerDto response = billerService.updateBillerStatus(1, false);

        assertNotNull(response);
        assertEquals(expectedResponse, response);
        assertFalse(biller.getIsActive());

        verify(billerRepository).findById(1);
        verify(billerRepository).save(biller);
        verify(billerDtoMapper).toDto(biller);
    }

    // GET BILLER BY ID

    @Test
    void shouldReturnBillerById() {
        Biller biller = createBiller(1, "TEST", true);
        BillerDto expectedResponse = org.mockito.Mockito.mock(BillerDto.class);

        when(billerRepository.findById(1))
                .thenReturn(Optional.of(biller));

        when(billerDtoMapper.toDto(biller))
                .thenReturn(expectedResponse);

        BillerDto response = billerService.getBiller(1);

        assertNotNull(response);
        assertEquals(expectedResponse, response);

        verify(billerRepository).findById(1);
        verify(billerDtoMapper).toDto(biller);
    }

    @Test
    void shouldThrowExceptionWhenBillerDoesNotExist() {
        when(billerRepository.findById(999))
                .thenReturn(Optional.empty());

        assertThrows(
                ResourceNotFoundException.class,
                () -> billerService.getBiller(999)
        );

        verify(billerDtoMapper, never()).toDto(any(Biller.class));
    }

    // UPDATE BILLER

    @Test
    void shouldUpdateBillerSuccessfully() {
        Biller existing = createBiller(1, "OLD_CODE", true);
        CreateBillerRequest request = createRequest("NEW_CODE");

        when(billerRepository.findById(1))
                .thenReturn(Optional.of(existing));

        when(billerRepository.existsByCodeIgnoreCaseAndIdNot("NEW_CODE", 1))
                .thenReturn(false);

        when(billerRepository.save(existing))
                .thenReturn(existing);

        billerService.updateBiller(1, request);

        assertEquals("NEW_CODE", existing.getCode());
        assertEquals("Test Biller", existing.getName());
        assertEquals("REST_JSON", existing.getIntegrationType());
        assertEquals(30, existing.getTimeoutSeconds());
        assertEquals(60, existing.getCallbackWaitSeconds());

        verify(billerRepository).save(existing);
        verify(billerDtoMapper).toDto(existing);
    }

    @Test
    void shouldRejectUpdateWithDuplicateCode() {
        Biller existing = createBiller(1, "OLD_CODE", true);
        CreateBillerRequest request = createRequest("EXISTING_CODE");

        when(billerRepository.findById(1))
                .thenReturn(Optional.of(existing));

        when(billerRepository.existsByCodeIgnoreCaseAndIdNot(
                "EXISTING_CODE", 1))
                .thenReturn(true);

        assertThrows(
                DuplicateResourceException.class,
                () -> billerService.updateBiller(1, request)
        );

        verify(billerRepository, never()).save(any(Biller.class));
    }

    // GET ACTIVE BILLERS

    @Test
    void shouldReturnOnlyActiveBillers() {
        Biller active = createBiller(1, "ACTIVE", true);

        when(billerRepository.findByIsActiveTrue())
                .thenReturn(List.of(active));

        List<BillerDto> response = billerService.getActiveBillers();

        assertNotNull(response);
        assertEquals(1, response.size());

        verify(billerRepository).findByIsActiveTrue();
        verify(billerDtoMapper).toDto(active);
    }
}
