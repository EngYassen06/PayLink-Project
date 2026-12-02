
package com.paylink.paylink_backend.biller.service;

import com.paylink.paylink_backend.biller.dtos.BillerDto;
import com.paylink.paylink_backend.biller.dtos.CreateBillerRequest;
import com.paylink.paylink_backend.biller.mappers.BillerDtoMapper;
import com.paylink.paylink_backend.biller.services.BillerService;
import com.paylink.paylink_backend.common.entity.Biller;
import com.paylink.paylink_backend.common.exception.DuplicateResourceException;
import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
import com.paylink.paylink_backend.common.repository.BillerRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BillerServiceTest {

    @Mock
    private BillerRepository billerRepository;

    @Mock
    private BillerDtoMapper billerDtoMapper;

    private BillerService billerService;

    @BeforeEach
    void setUp() {
        billerService = new BillerService(
                billerDtoMapper,
                billerRepository
        );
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

        when(billerRepository.existsByCodeIgnoreCase("TEST_CODE"))
                .thenReturn(false);

        when(billerDtoMapper.toEntity(request))
                .thenReturn(mappedBiller);

        when(billerRepository.save(any(Biller.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Biller response = billerService.createBiller(request);

        assertNotNull(response);
        assertEquals("TEST_CODE", response.getCode());

        verify(billerRepository).existsByCodeIgnoreCase("TEST_CODE");
        verify(billerDtoMapper).toEntity(request);
        verify(billerRepository).save(mappedBiller);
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

    // DELETE BILLER (SOFT DELETE)

    @Test
    void shouldDeactivateBillerInsteadOfDeletingIt() {
        Biller biller = createBiller(1, "TEST", true);

        when(billerRepository.findById(1))
                .thenReturn(Optional.of(biller));

        billerService.deleteBiller(1);

        assertFalse(biller.getIsActive());

        verify(billerRepository).findById(1);
        verify(billerRepository, never()).delete(any(Biller.class));
    }

    @Test
    void shouldThrowExceptionWhenDeletingNonExistingBiller() {
        when(billerRepository.findById(999))
                .thenReturn(Optional.empty());

        assertThrows(
                ResourceNotFoundException.class,
                () -> billerService.deleteBiller(999)
        );

        verify(billerRepository, never()).delete(any(Biller.class));
    }

    // UPDATE BILLER STATUS

    @Test
    void shouldUpdateBillerStatus() {
        Biller biller = createBiller(1, "TEST", true);

        when(billerRepository.findById(1))
                .thenReturn(Optional.of(biller));

        when(billerRepository.save(biller))
                .thenReturn(biller);

        Biller response = billerService.updateBillerStatus(1, false);

        assertNotNull(response);
        assertFalse(response.getIsActive());

        verify(billerRepository).save(biller);
    }

    // GET BILLER BY ID

    @Test
    void shouldReturnBillerById() {
        Biller biller = createBiller(1, "TEST", true);

        when(billerRepository.findById(1))
                .thenReturn(Optional.of(biller));

        billerService.getBiller(1);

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
