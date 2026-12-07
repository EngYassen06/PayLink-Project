package com.paylink.paylink_backend.biller.mappers;

import com.paylink.paylink_backend.biller.dtos.BillerServiceDto;
import com.paylink.paylink_backend.biller.dtos.ServiceDto;
import com.paylink.paylink_backend.biller.dtos.ServiceInputFieldDto;
import com.paylink.paylink_backend.common.entity.Biller;
import com.paylink.paylink_backend.common.entity.BillerService;
import com.paylink.paylink_backend.common.entity.ServiceInputField;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.List;

@Mapper(componentModel = "spring")
public interface BillerServiceMapper {

    @Mapping(target = "billerId", source = "biller.id")
    @Mapping(target = "billerCode", source = "biller.code")
    @Mapping(target = "billerName", source = "biller.name")
    @Mapping(target = "services", source = "services")
    BillerServiceDto toResponse(
            Biller biller,
            List<BillerService> services
    );

    ServiceDto toServiceDto(BillerService service);

    @Mapping(source = "isRequired", target = "required")
    ServiceInputFieldDto toInputFieldDto(ServiceInputField field);
}