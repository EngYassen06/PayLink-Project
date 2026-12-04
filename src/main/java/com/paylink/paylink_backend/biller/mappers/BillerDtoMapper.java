package com.paylink.paylink_backend.biller.mappers;

import com.paylink.paylink_backend.biller.dtos.BillerDto;
import com.paylink.paylink_backend.biller.dtos.CreateBillerRequest;
import com.paylink.paylink_backend.common.entity.Biller;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.springframework.stereotype.Component;

@Component
@Mapper(componentModel = "spring")
public interface BillerDtoMapper {

    @Mapping(source = "id", target = "id")
    BillerDto toDto(Biller biller);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "createdAt", ignore = true)
    Biller toEntity(CreateBillerRequest request);
}