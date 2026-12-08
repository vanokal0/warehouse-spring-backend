package com.vanokal0.warehouse_backend.controllers;

import com.vanokal0.warehouse_backend.dto.StoragePlaceDTO;
import com.vanokal0.warehouse_backend.services.StoragePlaceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class SpotPointerControllersTest {

    @Mock
    private StoragePlaceService storagePlaceService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new StoragePlaceController(storagePlaceService))
                .setControllerAdvice(new SpotPointerExceptionHandler())
                .build();
    }

    @Test
    void legacyGraphMapEndpoints_areGone() throws Exception {
        mockMvc.perform(get("/api/warehouses/MA1/map")).andExpect(status().isNotFound());
        mockMvc.perform(put("/api/warehouses/MA1/map").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void createStoragePlace_returns201() throws Exception {
        when(storagePlaceService.create(eq("MA1-1"), any())).thenReturn(new StoragePlaceDTO("A-01", "MA1-1", "MA1", null));

        mockMvc.perform(post("/api/rooms/MA1-1/storage-places").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"A-01\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("A-01"));
    }

    @Test
    void listStoragePlacesByRoom() throws Exception {
        when(storagePlaceService.getByRoom("MA1-1")).thenReturn(List.of(new StoragePlaceDTO("A-01", "MA1-1", "MA1", "T1")));

        mockMvc.perform(get("/api/rooms/MA1-1/storage-places"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].nodeCode").value("T1"));
    }

    @Test
    void getStoragePlaceByCode_keepsDotsInCode() throws Exception {
        when(storagePlaceService.getByCode("A.01")).thenReturn(new StoragePlaceDTO("A.01", "MA1-1", "MA1", "T1"));

        mockMvc.perform(get("/api/storage-places/A.01"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.warehouseNumber").value("MA1"));
    }

    @Test
    void archiveStoragePlace_returns204_or409() throws Exception {
        mockMvc.perform(delete("/api/storage-places/A-01")).andExpect(status().isNoContent());
        verify(storagePlaceService).archive("A-01");

        doThrow(new IllegalStateException("linked")).when(storagePlaceService).archive("A-02");
        mockMvc.perform(delete("/api/storage-places/A-02"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("linked"));
    }
}
