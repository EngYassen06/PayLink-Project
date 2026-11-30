package com.paylink.paylink_backend.biller.services;


import com.paylink.paylink_backend.biller.dtos.BillerDto;
import com.paylink.paylink_backend.biller.dtos.CreateBillerRequest;
import com.paylink.paylink_backend.biller.mappers.BillerDtoMapper;
import com.paylink.paylink_backend.common.entity.Biller;
import com.paylink.paylink_backend.common.repository.BillerRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.AllArgsConstructor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
@AllArgsConstructor
public class BillerService {

    private BillerDtoMapper billerDtoMapper;
    private final BillerRepository billerRepository;

    public Biller createBiller(CreateBillerRequest request) {
        Biller biller = new Biller();

        var newBiller = billerDtoMapper.toEntity(request);
        biller.setCreatedAt(Instant.now());
        billerRepository.save(newBiller);

        return newBiller;
    }

    public List<BillerDto> getAllBillers() {
        return billerRepository.findAll()
                .stream()
                .map(billerDtoMapper::toDto)
                .toList();
    }

    public void deleteBiller(Integer id) {
        try {
            var biller = billerRepository.findById(id);
            if (biller.isPresent()) {
                billerRepository.delete(biller.get());
            } else {
                throw new RuntimeException("Biller not found with id: " + id);
            }
        }
        catch (Exception e) {
            throw new RuntimeException("Error deleting biller with id: " + id, e);
        }
    }

    @Transactional
    public Biller updateBillerStatus(Integer id, Boolean isActive) {
        Biller biller = billerRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Biller not found with id: " + id));

        biller.setIsActive(isActive);
        return billerRepository.save(biller);
    }

    public BillerDto getBiller(Integer id) {
        Biller biller = billerRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Biller not found with id: " + id));
        return billerDtoMapper.toDto(biller);
    }
}
