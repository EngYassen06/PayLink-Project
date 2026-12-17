package com.paylink.paylink_backend.biller.services;

import com.paylink.paylink_backend.audit.AuditService;
import com.paylink.paylink_backend.biller.dtos.BillerDto;
import com.paylink.paylink_backend.biller.dtos.BillerServiceDto;
import com.paylink.paylink_backend.biller.dtos.BillerServiceResponse;
import com.paylink.paylink_backend.biller.dtos.CreateBillerRequest;
import com.paylink.paylink_backend.biller.dtos.CreateBillerServiceRequest;
import com.paylink.paylink_backend.biller.dtos.UpdateServiceStatusRequest;
import com.paylink.paylink_backend.biller.mappers.BillerDtoMapper;
import com.paylink.paylink_backend.biller.mappers.BillerServiceMapper;
import com.paylink.paylink_backend.common.entity.Biller;
import com.paylink.paylink_backend.common.entity.FeeRule;
import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.exception.DuplicateResourceException;
import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
import com.paylink.paylink_backend.common.repository.BillerRepository;
import com.paylink.paylink_backend.common.repository.BillerServiceRepository;
import com.paylink.paylink_backend.common.repository.FeeRuleRepository;
import com.paylink.paylink_backend.common.repository.UserRepository;
import lombok.AllArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
@AllArgsConstructor
public class BillerService {

    private final BillerDtoMapper billerDtoMapper;
    private final BillerRepository billerRepository;
    private final BillerServiceMapper billerServiceMapper;
    private final BillerServiceRepository billerServiceRepository;
    private final FeeRuleRepository feeRuleRepository;
    private final UserRepository userRepository;
    private final AuditService auditService;

    @Transactional
    public BillerServiceResponse createBillerService(
            Integer billerId,
            CreateBillerServiceRequest request
    ) {
        Long actorUserId = resolveActorUserId();

        Biller biller = billerRepository.findById(billerId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Biller not found with id: " + billerId
                ));

        String normalizedCode = request.code().trim().toUpperCase();
        if (billerServiceRepository.existsByBiller_IdAndCodeIgnoreCase(billerId, normalizedCode)) {
            throw new DuplicateResourceException(
                    "Service with code '" + normalizedCode + "' already exists for biller " + billerId
            );
        }

        if (request.minAmount().compareTo(request.maxAmount()) > 0) {
            throw new IllegalArgumentException("Minimum amount must not exceed maximum amount");
        }

        FeeRule feeRule = feeRuleRepository.findById(request.feeRuleId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Fee rule not found with id: " + request.feeRuleId()
                ));

        com.paylink.paylink_backend.common.entity.BillerService service =
                new com.paylink.paylink_backend.common.entity.BillerService();
        service.setBiller(biller);
        service.setFeeRule(feeRule);
        service.setCode(normalizedCode);
        service.setName(request.name().trim());
        service.setCategory(request.category().trim());
        service.setMinAmount(request.minAmount());
        service.setMaxAmount(request.maxAmount());
        service.setIsActive(false);

        com.paylink.paylink_backend.common.entity.BillerService savedService =
                billerServiceRepository.save(service);

        String entityId = savedService.getId() != null
                ? String.valueOf(savedService.getId())
                : normalizedCode;
        String newValue = "code=" + savedService.getCode()
                + ", name=" + savedService.getName()
                + ", category=" + savedService.getCategory()
                + ", minAmount=" + savedService.getMinAmount()
                + ", maxAmount=" + savedService.getMaxAmount()
                + ", isActive=" + savedService.getIsActive();
        auditService.log(
                actorUserId,
                "BILLER_SERVICE_CREATED",
                "BILLER_SERVICE",
                entityId,
                "Created service " + normalizedCode + " for biller " + billerId,
                null,
                newValue
        );

        return toServiceResponse(savedService);
    }

    @Transactional
    public BillerServiceResponse updateBillerServiceStatus(
            Integer billerId,
            Integer serviceId,
            UpdateServiceStatusRequest request
    ) {
        Long actorUserId = resolveActorUserId();

        com.paylink.paylink_backend.common.entity.BillerService service =
                billerServiceRepository.findById(serviceId)
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "Service not found with id: " + serviceId
                        ));

        if (!service.getBiller().getId().equals(billerId)) {
            throw new ResourceNotFoundException(
                    "Service not found with id: " + serviceId + " for biller: " + billerId
            );
        }

        String oldValue = "isActive=" + service.getIsActive();
        service.setIsActive(request.isActive());
        com.paylink.paylink_backend.common.entity.BillerService saved =
                billerServiceRepository.save(service);
        String newValue = "isActive=" + saved.getIsActive();

        auditService.log(
                actorUserId,
                "BILLER_SERVICE_STATUS_UPDATED",
                "BILLER_SERVICE",
                String.valueOf(serviceId),
                "Updated service " + serviceId + " active status to " + request.isActive(),
                oldValue,
                newValue
        );

        return toServiceResponse(saved);
    }

    @Transactional
    public BillerDto createBiller(CreateBillerRequest request) {
        Long actorUserId = resolveActorUserId();

        String normalizedCode = request.code().trim().toUpperCase();

        if (billerRepository.existsByCodeIgnoreCase(normalizedCode)) {
            throw new DuplicateResourceException(
                    "Biller with code '" + normalizedCode + "' already exists"
            );
        }

        Biller biller = billerDtoMapper.toEntity(request);
        biller.setCode(normalizedCode);

        Biller savedBiller = billerRepository.save(biller);

        String entityId = savedBiller.getId() != null
                ? String.valueOf(savedBiller.getId())
                : normalizedCode;
        String auditReason = (request.reason() != null && !request.reason().isBlank())
                ? request.reason().trim()
                : "Created biller " + normalizedCode;
        auditService.log(
                actorUserId,
                "BILLER_CREATED",
                "BILLER",
                entityId,
                auditReason,
                null,
                formatBillerSnapshot(savedBiller)
        );

        return billerDtoMapper.toDto(savedBiller);
    }

    public List<BillerDto> getAllBillers() {
        return billerRepository.findAll()
                .stream()
                .map(billerDtoMapper::toDto)
                .toList();
    }

    @Transactional
    public BillerDto updateBillerStatus(Integer id, Boolean isActive) {
        Long actorUserId = resolveActorUserId();

        Biller biller = billerRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Biller not found with id: " + id
                ));

        String oldValue = "isActive=" + biller.getIsActive();
        biller.setIsActive(isActive);

        Biller updatedBiller = billerRepository.save(biller);
        String newValue = "isActive=" + updatedBiller.getIsActive();

        auditService.log(
                actorUserId,
                "BILLER_STATUS_UPDATED",
                "BILLER",
                String.valueOf(id),
                "Updated biller " + id + " active status to " + isActive,
                oldValue,
                newValue
        );

        return billerDtoMapper.toDto(updatedBiller);
    }

    public BillerDto getBiller(Integer id) {
        Biller biller = billerRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Biller not found with id: " + id));
        return billerDtoMapper.toDto(biller);
    }

    @Transactional
    public BillerDto updateBiller(Integer id, CreateBillerRequest request) {
        Long actorUserId = resolveActorUserId();

        Biller biller = billerRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Biller not found with id: " + id));

        String normalizedCode = request.code().trim().toUpperCase();
        if (billerRepository.existsByCodeIgnoreCaseAndIdNot(normalizedCode, id)) {
            throw new DuplicateResourceException("Biller with code '" + normalizedCode + "' already exists");
        }

        String oldValue = formatBillerSnapshot(biller);

        biller.setName(request.name().trim());
        biller.setCode(normalizedCode);
        biller.setIntegrationType(request.integrationType());
        biller.setTimeoutSeconds(request.timeoutSeconds());
        biller.setCallbackWaitSeconds(request.callbackWaitSeconds());

        Biller updatedBiller = billerRepository.save(biller);
        String newValue = formatBillerSnapshot(updatedBiller);
        String auditReason = (request.reason() != null && !request.reason().isBlank())
                ? request.reason().trim()
                : "Updated biller " + normalizedCode;

        auditService.log(
                actorUserId,
                "BILLER_UPDATED",
                "BILLER",
                String.valueOf(id),
                auditReason,
                oldValue,
                newValue
        );

        return billerDtoMapper.toDto(updatedBiller);
    }

    public List<BillerDto> getActiveBillers() {
        return billerRepository.findByIsActiveTrue()
                .stream()
                .map(billerDtoMapper::toDto)
                .toList();
    }

    public BillerServiceDto getServicesByBillerId(Integer billerId) {

        Biller biller = billerRepository.findById(billerId)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Biller not found with id: " + billerId
                        ));

        List<com.paylink.paylink_backend.common.entity.BillerService> services =
                billerServiceRepository.findByBillerId(billerId);

        return billerServiceMapper.toResponse(biller, services);
    }

    private String formatBillerSnapshot(Biller biller) {
        return "code=" + biller.getCode()
                + ", name=" + biller.getName()
                + ", integrationType=" + biller.getIntegrationType()
                + ", timeoutSeconds=" + biller.getTimeoutSeconds()
                + ", callbackWaitSeconds=" + biller.getCallbackWaitSeconds()
                + ", isActive=" + biller.getIsActive();
    }

    private Long resolveActorUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || authentication.getName() == null
                || authentication.getName().isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "Authenticated admin user not found");
        }
        return userRepository.findByEmail(authentication.getName())
                .map(User::getUserId)
                .map(Integer::longValue)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "Authenticated admin user not found"));
    }

    private BillerServiceResponse toServiceResponse(
            com.paylink.paylink_backend.common.entity.BillerService service
    ) {
        return new BillerServiceResponse(
                service.getId(),
                service.getCode(),
                service.getName(),
                service.getCategory(),
                service.getMinAmount(),
                service.getMaxAmount(),
                service.getIsActive()
        );
    }
}