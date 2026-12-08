package com.vanokal0.warehouse_backend.mappers;

import com.vanokal0.warehouse_backend.dto.StoragePlaceDTO;
import com.vanokal0.warehouse_backend.model.StoragePlace;
import org.springframework.stereotype.Component;

@Component
public class StoragePlaceMapper implements ModelDTOMapper<StoragePlace, StoragePlaceDTO> {
    @Override
    public StoragePlaceDTO toDTO(StoragePlace place) {
        return toDTO(place, null);
    }

    public StoragePlaceDTO toDTO(StoragePlace place, String nodeCode) {
        return new StoragePlaceDTO(
                place.getCode(),
                place.getRoom().getRoomNumber(),
                place.getRoom().getWarehouse().getNumber(),
                nodeCode
        );
    }
}
