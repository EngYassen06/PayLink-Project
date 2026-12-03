package com.paylink.paylink_backend.biller.services;


import com.paylink.paylink_backend.biller.dtos.BillerDto;
import com.paylink.paylink_backend.biller.dtos.CreateBillerRequest;
import com.paylink.paylink_backend.biller.mappers.BillerDtoMapper;
import com.paylink.paylink_backend.common.entity.Biller;
import com.paylink.paylink_backend.common.exception.DuplicateResourceException;
import com.paylink.paylink_backend.common.repository.BillerRepository;
import com.paylink.paylink_backend.common.exception.ResourceNotFoundException;
import lombok.AllArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@AllArgsConstructor
public class BillerService {

    private final BillerDtoMapper billerDtoMapper;
    private final BillerRepository billerRepository;

    public BillerDto createBiller(CreateBillerRequest request) {
        String normalizedCode = request.code().trim().toUpperCase();

        if (billerRepository.existsByCodeIgnoreCase(normalizedCode)) {
            throw new DuplicateResourceException(
                    "Biller with code '" + normalizedCode + "' already exists"
            );
        }

        Biller biller = billerDtoMapper.toEntity(request);
        biller.setCode(normalizedCode);

        Biller savedBiller = billerRepository.save(biller);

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
        Biller biller = billerRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Biller not found with id: " + id
                ));

        biller.setIsActive(isActive);

        Biller updatedBiller = billerRepository.save(biller);

        return billerDtoMapper.toDto(updatedBiller);
    }

    public BillerDto getBiller(Integer id) {
        Biller biller = billerRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Biller not found with id: " + id));
        return billerDtoMapper.toDto(biller);
    }

    @Transactional
    public BillerDto updateBiller(Integer id, CreateBillerRequest request) {
        Biller biller = billerRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Biller not found with id: " + id));

        String normalizedCode = request.code().trim().toUpperCase();
        if (billerRepository.existsByCodeIgnoreCaseAndIdNot(normalizedCode, id)) {
            throw new DuplicateResourceException("Biller with code '" + normalizedCode + "' already exists");
        }

        biller.setName(request.name().trim());
        biller.setCode(normalizedCode);
        biller.setIntegrationType(request.integrationType());
        biller.setTimeoutSeconds(request.timeoutSeconds());
        biller.setCallbackWaitSeconds(request.callbackWaitSeconds());

        Biller updatedBiller = billerRepository.save(biller);
        return billerDtoMapper.toDto(updatedBiller);
    }

    public List<BillerDto> getActiveBillers() {
        return billerRepository.findByIsActiveTrue()
                .stream()
                .map(billerDtoMapper::toDto)
                .toList();
    }

}
