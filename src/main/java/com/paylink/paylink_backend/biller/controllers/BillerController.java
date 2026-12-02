package com.paylink.paylink_backend.biller.controllers;


import com.paylink.paylink_backend.biller.dtos.BillerDto;
import com.paylink.paylink_backend.biller.dtos.CreateBillerRequest;
import com.paylink.paylink_backend.biller.dtos.UpdateBillerStatusRequest;
import com.paylink.paylink_backend.biller.mappers.BillerDtoMapper;
import com.paylink.paylink_backend.biller.services.BillerService;
import com.paylink.paylink_backend.common.entity.Biller;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;


@RestController
@RequestMapping("api/")
public class BillerController {
    private final BillerService billerService;
    private final BillerDtoMapper billerDtoMapper;

    public BillerController(BillerService billerService, BillerDtoMapper billerDtoMapper) {
        this.billerService = billerService;
        this.billerDtoMapper = billerDtoMapper;
    }

    @GetMapping("admin/billers")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<BillerDto>> getAllBillers() {
        List<BillerDto> response = billerService.getAllBillers();

        return ResponseEntity.ok(response);
    }

    @GetMapping("billers")
    public ResponseEntity<List<BillerDto>> getActiveBillers() {
        List<BillerDto> response = billerService.getActiveBillers();

        return ResponseEntity.ok(response);
    }

    @GetMapping("admin/billers/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<BillerDto> getBillerById(@PathVariable Integer id) {
        BillerDto billerDto;

        try {
            billerDto = billerService.getBiller(id);
        }
        catch (Exception e) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(billerDto);
    }

    @PostMapping("admin/billers")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<BillerDto> createNewBiller(
            @Valid @RequestBody CreateBillerRequest request
    ) {
        Biller biller = billerService.createBiller(request);
        BillerDto billerDto = billerDtoMapper.toDto(biller);
        return ResponseEntity.status(HttpStatus.CREATED).body(billerDto);
    }

    @PutMapping("admin/billers/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<BillerDto> updateBiller(
            @PathVariable Integer id,
            @Valid @RequestBody CreateBillerRequest request
    ) {
        return ResponseEntity.ok(billerService.updateBiller(id, request));
    }


    @PatchMapping("admin/billers/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<BillerDto> updateBillerStatus(
            @PathVariable Integer id,
            @Valid @RequestBody UpdateBillerStatusRequest request
    ) {
        Biller updatedBiller = billerService.updateBillerStatus(id, request.isActive());
        return ResponseEntity.ok(billerDtoMapper.toDto(updatedBiller));
    }

    @DeleteMapping("admin/billers/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> deleteBiller(@PathVariable Integer id) {
        billerService.deleteBiller(id);
        return ResponseEntity.noContent().build();
    }
}
