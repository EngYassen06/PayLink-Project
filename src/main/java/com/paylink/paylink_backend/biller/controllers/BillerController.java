package com.paylink.paylink_backend.biller.controllers;


import com.paylink.paylink_backend.biller.dtos.BillerDto;
import com.paylink.paylink_backend.biller.dtos.BillerServiceDto;
import com.paylink.paylink_backend.biller.dtos.BillerServiceResponse;
import com.paylink.paylink_backend.biller.dtos.CreateBillerRequest;
import com.paylink.paylink_backend.biller.dtos.CreateBillerServiceRequest;
import com.paylink.paylink_backend.biller.dtos.UpdateBillerStatusRequest;
import com.paylink.paylink_backend.biller.dtos.UpdateServiceStatusRequest;
import com.paylink.paylink_backend.biller.mappers.BillerDtoMapper;
import com.paylink.paylink_backend.biller.services.BillerService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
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
        return ResponseEntity.ok(billerService.getBiller(id));
    }

    @PostMapping("admin/billers")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<BillerDto> createNewBiller(
            @Valid @RequestBody CreateBillerRequest request
    ) {
        BillerDto biller = billerService.createBiller(request);

        return ResponseEntity.status(HttpStatus.CREATED).body(biller);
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
        BillerDto updatedBiller = billerService.updateBillerStatus(id, request.isActive());
        return ResponseEntity.ok(updatedBiller);
    }

    @GetMapping("/billers/{id}/services")
    public ResponseEntity<BillerServiceDto> getServicesByBillerId(
            @PathVariable Integer id
    ) {
        BillerServiceDto response = billerService.getServicesByBillerId(id);
        return ResponseEntity.ok(response);
    }

    @PostMapping("admin/billers/{billerId}/services")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<BillerServiceResponse> createBillerService(
            @PathVariable Integer billerId,
            @Valid @RequestBody CreateBillerServiceRequest request
    ) {
        BillerServiceResponse response = billerService.createBillerService(billerId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PatchMapping("admin/billers/{billerId}/services/{serviceId}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<BillerServiceResponse> updateBillerServiceStatus(
            @PathVariable Integer billerId,
            @PathVariable Integer serviceId,
            @Valid @RequestBody UpdateServiceStatusRequest request
    ) {
        BillerServiceResponse response =
                billerService.updateBillerServiceStatus(billerId, serviceId, request);
        return ResponseEntity.ok(response);
    }

}
