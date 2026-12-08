package com.vanokal0.warehouse_backend.controllers;

import com.vanokal0.warehouse_backend.dto.SpotTaskDTO;
import com.vanokal0.warehouse_backend.dto.SpotTaskGuestCompleteDTO;
import com.vanokal0.warehouse_backend.model.SpotTaskStatus;
import com.vanokal0.warehouse_backend.services.GuestAccessDeniedException;
import com.vanokal0.warehouse_backend.services.GuestAccessExpiredException;
import com.vanokal0.warehouse_backend.services.SpotTaskService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class SpotTaskGuestControllerTest {

    @Mock
    private SpotTaskService spotTaskService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new SpotTaskGuestController(spotTaskService))
                .setControllerAdvice(new SpotPointerExceptionHandler())
                .build();
    }

    private static SpotTaskDTO guestCard(String status) {
        return new SpotTaskDTO("ST-100001", "PLACEMENT", status, "MA1", "O-1", "Milk", 4, 10, null, null, null,
                null, "LB-1", "D1-1T", null, null, "Guest Driver", 117, Instant.parse("2026-12-04T10:30:00Z"),
                Instant.parse("2026-12-04T10:00:00Z"), null, null, null, null, 1);
    }

    @Test
    void get_and_start_passTokenHeader_andDisableCaching() throws Exception {
        when(spotTaskService.guestGet("ST-100001", "tok")).thenReturn(guestCard("PENDING"));
        mockMvc.perform(get("/api/guest/spot-tasks/ST-100001").header("X-Guest-Token", "tok"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.guestName").value("Guest Driver"))
                .andExpect(jsonPath("$.assignedEmployeeId").doesNotExist());

        when(spotTaskService.guestStart("ST-100001", "tok")).thenReturn(guestCard("IN_PROGRESS"));
        mockMvc.perform(post("/api/guest/spot-tasks/ST-100001/start").header("X-Guest-Token", "tok"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
    }

    @Test
    void complete_passesPlaceCode() throws Exception {
        when(spotTaskService.guestComplete(eq("ST-100001"), eq("tok"), any())).thenReturn(guestCard("COMPLETED"));

        mockMvc.perform(post("/api/guest/spot-tasks/ST-100001/complete").header("X-Guest-Token", "tok")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"storagePlaceCode\":\"A-01\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        ArgumentCaptor<SpotTaskGuestCompleteDTO> captor = ArgumentCaptor.forClass(SpotTaskGuestCompleteDTO.class);
        verify(spotTaskService).guestComplete(eq("ST-100001"), eq("tok"), captor.capture());
        assertThat(captor.getValue().getStoragePlaceCode()).isEqualTo("A-01");
    }

    @Test
    void mapsInvalidTokenTo401_endedAccessTo410_andConflictsTo409() throws Exception {
        when(spotTaskService.guestGet(eq("ST-100001"), isNull()))
                .thenThrow(new GuestAccessDeniedException("Guest access token is required."));
        mockMvc.perform(get("/api/guest/spot-tasks/ST-100001"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Guest access token is required."));

        when(spotTaskService.guestStart("ST-100001", "old")).thenThrow(new GuestAccessExpiredException(
                "Guest access to task ST-100001 has ended; the task is COMPLETED.", "ST-100001", SpotTaskStatus.COMPLETED));
        mockMvc.perform(post("/api/guest/spot-tasks/ST-100001/start").header("X-Guest-Token", "old"))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.taskNumber").value("ST-100001"))
                .andExpect(jsonPath("$.taskStatus").value("COMPLETED"));

        when(spotTaskService.guestComplete(eq("ST-100001"), eq("tok"), any()))
                .thenThrow(new IllegalStateException("must be started"));
        mockMvc.perform(post("/api/guest/spot-tasks/ST-100001/complete").header("X-Guest-Token", "tok")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"storagePlaceCode\":\"A-01\"}"))
                .andExpect(status().isConflict());
    }
}
