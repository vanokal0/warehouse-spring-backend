package com.vanokal0.warehouse_backend.controllers;

import com.vanokal0.warehouse_backend.dto.SpotTaskCompleteDTO;
import com.vanokal0.warehouse_backend.dto.SpotTaskCreateDTO;
import com.vanokal0.warehouse_backend.dto.SpotTaskDTO;
import com.vanokal0.warehouse_backend.dto.SpotTaskGuestAccessDTO;
import com.vanokal0.warehouse_backend.dto.SpotTaskGuestDelegateDTO;
import com.vanokal0.warehouse_backend.dto.SpotTaskStartDTO;
import com.vanokal0.warehouse_backend.services.SpotTaskService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class SpotTaskControllerTest {

    @Mock
    private SpotTaskService spotTaskService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new SpotTaskController(spotTaskService))
                .setControllerAdvice(new SpotPointerExceptionHandler())
                .build();
    }

    private static SpotTaskDTO card(String status) {
        return new SpotTaskDTO("ST-100001", "PLACEMENT", status, "MA1", "O-1", "Milk", 4, 10, "MA1-1", "A-01", "T1",
                null, null, null, null, null, null, null, null, Instant.parse("2026-12-04T10:00:00Z"), null, null, null, null, 0);
    }

    @Test
    void create_returns201_andPassesBody() throws Exception {
        when(spotTaskService.create(any())).thenReturn(card("PENDING"));

        mockMvc.perform(post("/api/spot-tasks").contentType(MediaType.APPLICATION_JSON).content("""
                        {"type":"PLACEMENT","warehouseNumber":"MA1","orderNumber":"O-1","product":"Milk","quantity":4,
                         "lotBookingNumber":"LB-1","assignedEmployeeId":117}
                        """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.taskNumber").value("ST-100001"))
                .andExpect(jsonPath("$.targetNodeCode").value("T1"));

        ArgumentCaptor<SpotTaskCreateDTO> captor = ArgumentCaptor.forClass(SpotTaskCreateDTO.class);
        verify(spotTaskService).create(captor.capture());
        assertThat(captor.getValue().getAssignedEmployeeId()).isEqualTo(117);
        assertThat(captor.getValue().getWarehouseNumber()).isEqualTo("MA1");
        assertThat(captor.getValue().getLotBookingNumber()).isEqualTo("LB-1");
    }

    @Test
    void complete_returns200_or409_or400() throws Exception {
        SpotTaskDTO done = new SpotTaskDTO("ST-100001", "PLACEMENT", "COMPLETED", "MA1", "O-1", "Milk", 4, 10, "MA1-1",
                "A-01", "T1", null, "LB-1", "D1-1T", 117, "Olena Operator", null, null, null,
                Instant.parse("2026-12-04T10:00:00Z"),
                Instant.parse("2026-12-04T10:05:00Z"), Instant.parse("2026-12-04T10:20:00Z"), "PL-500", null, 2);
        when(spotTaskService.complete(eq("ST-100001"), any())).thenReturn(done);
        mockMvc.perform(post("/api/spot-tasks/ST-100001/complete").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeId\":117,\"storagePlaceCode\":\"A-01\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.placementNumber").value("PL-500"))
                .andExpect(jsonPath("$.completedAt").exists());
        ArgumentCaptor<SpotTaskCompleteDTO> captor = ArgumentCaptor.forClass(SpotTaskCompleteDTO.class);
        verify(spotTaskService).complete(eq("ST-100001"), captor.capture());
        assertThat(captor.getValue().getEmployeeId()).isEqualTo(117);
        assertThat(captor.getValue().getStoragePlaceCode()).isEqualTo("A-01");

        when(spotTaskService.complete(eq("ST-2"), any())).thenThrow(new IllegalStateException("already completed"));
        mockMvc.perform(post("/api/spot-tasks/ST-2/complete").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeId\":117,\"storagePlaceCode\":\"A-02\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("already completed"));

        when(spotTaskService.complete(eq("ST-3"), any())).thenThrow(new IllegalArgumentException("not a TARGET node"));
        mockMvc.perform(post("/api/spot-tasks/ST-3/complete").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeId\":117,\"storagePlaceCode\":\"X-1\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void delegateToGuest_returns201WithToken_noStore_andRevokeReturnsTask() throws Exception {
        when(spotTaskService.delegateToGuest(eq("ST-100001"), any())).thenReturn(new SpotTaskGuestAccessDTO("ST-100001",
                "Guest Driver", 117, "tok", Instant.parse("2026-12-04T10:30:00Z"), "/guest/spot-tasks/ST-100001#token=tok"));
        mockMvc.perform(post("/api/spot-tasks/ST-100001/guest-access").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeId\":117,\"guestName\":\"Guest Driver\",\"ttlMinutes\":15}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.accessToken").value("tok"))
                .andExpect(jsonPath("$.guestPath").value("/guest/spot-tasks/ST-100001#token=tok"));
        ArgumentCaptor<SpotTaskGuestDelegateDTO> captor = ArgumentCaptor.forClass(SpotTaskGuestDelegateDTO.class);
        verify(spotTaskService).delegateToGuest(eq("ST-100001"), captor.capture());
        assertThat(captor.getValue().getTtlMinutes()).isEqualTo(15);
        assertThat(captor.getValue().getGuestName()).isEqualTo("Guest Driver");

        when(spotTaskService.revokeGuestAccess("ST-100001", 117)).thenReturn(card("PENDING"));
        mockMvc.perform(delete("/api/spot-tasks/ST-100001/guest-access").param("employeeId", "117"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void list_passesFilters() throws Exception {
        when(spotTaskService.list("MA1", "PENDING", null, 117)).thenReturn(List.of(card("PENDING")));

        mockMvc.perform(get("/api/spot-tasks").param("warehouseNumber", "MA1").param("status", "PENDING")
                        .param("employeeId", "117"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("PENDING"));
    }

    @Test
    void get_returns404Problem() throws Exception {
        when(spotTaskService.get("ST-404")).thenThrow(new NoSuchElementException("Task ST-404 not found."));

        mockMvc.perform(get("/api/spot-tasks/ST-404"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Task ST-404 not found."));
    }

    @Test
    void start_returns200_or409() throws Exception {
        when(spotTaskService.start(eq("ST-100001"), any())).thenReturn(card("IN_PROGRESS"));
        mockMvc.perform(post("/api/spot-tasks/ST-100001/start").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeId\":117}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        ArgumentCaptor<SpotTaskStartDTO> captor = ArgumentCaptor.forClass(SpotTaskStartDTO.class);
        verify(spotTaskService).start(eq("ST-100001"), captor.capture());
        assertThat(captor.getValue().getEmployeeId()).isEqualTo(117);

        when(spotTaskService.start(eq("ST-2"), any())).thenThrow(new IllegalStateException("already in progress"));
        mockMvc.perform(post("/api/spot-tasks/ST-2/start").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeId\":118}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("already in progress"));

        when(spotTaskService.start(eq("ST-3"), any())).thenThrow(new OptimisticLockingFailureException("stale"));
        mockMvc.perform(post("/api/spot-tasks/ST-3/start").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeId\":118}"))
                .andExpect(status().isConflict());
    }
}
