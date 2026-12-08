package com.vanokal0.warehouse_backend.controllers;

import com.vanokal0.warehouse_backend.dto.*;
import com.vanokal0.warehouse_backend.services.FloorplanService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.NoSuchElementException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class FloorplanControllerTest {

    @Mock
    private FloorplanService floorplanService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new FloorplanController(floorplanService))
                .setControllerAdvice(new SpotPointerExceptionHandler())
                .build();
    }

    private static FloorplanDTO floorplan(List<NavNodeDTO> beacons) {
        return new FloorplanDTO("MA1", 2, 3, 3, List.of("WDW", "WFW", "WWW"), List.of("...", ".A.", "..."),
                List.of(new FloorplanRoomDTO("A", "MA1-1")), new GridCellDTO(1, 0), List.of(), beacons);
    }

    @Test
    void getFloorplan_returnsVisualDocument_withoutBeacons() throws Exception {
        when(floorplanService.getFloorplan("MA1"))
                .thenReturn(floorplan(List.of(new NavNodeDTO("R1", "ROUTING", 1.5, 1.5, null, null))));

        mockMvc.perform(get("/api/warehouses/MA1/floorplan"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tiles[0]").value("WDW"))
                .andExpect(jsonPath("$.roomCells[1]").value(".A."))
                .andExpect(jsonPath("$.entrance.x").value(1))
                .andExpect(jsonPath("$.rooms[0].roomNumber").value("MA1-1"))
                .andExpect(jsonPath("$.beacons").doesNotExist());
    }

    @Test
    void getFloorplan_returnsProblem404_whenNotConfigured() throws Exception {
        when(floorplanService.getFloorplan("MA1"))
                .thenThrow(new NoSuchElementException("Floorplan for warehouse MA1 is not configured."));

        mockMvc.perform(get("/api/warehouses/MA1/floorplan"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Floorplan for warehouse MA1 is not configured."));
    }

    @Test
    void saveFloorplan_acceptsWriteOnlyBeacons() throws Exception {
        when(floorplanService.saveFloorplan(eq("MA1"), any())).thenReturn(floorplan(null));

        mockMvc.perform(put("/api/warehouses/MA1/floorplan").contentType(MediaType.APPLICATION_JSON).content("""
                        {"version":1,"width":3,"height":3,"tiles":["WDW","WFW","WWW"],"roomCells":["...",".A.","..."],
                         "rooms":[{"key":"A","roomNumber":"MA1-1"}],"entrance":{"x":1,"y":0},
                         "shelves":[{"code":"SH-1","x":1,"y":1,"width":1,"height":1,
                                     "storagePlaces":[{"storagePlaceCode":"A-01","x":1,"y":1,"level":2}]}],
                         "beacons":[{"code":"T1","type":"TARGET","beaconId":"MOCK-T1","storagePlaceCode":"A-01"}]}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.beacons").doesNotExist());

        ArgumentCaptor<FloorplanDTO> captor = ArgumentCaptor.forClass(FloorplanDTO.class);
        verify(floorplanService).saveFloorplan(eq("MA1"), captor.capture());
        FloorplanDTO body = captor.getValue();
        assertThat(body.getVersion()).isEqualTo(1);
        assertThat(body.getEntrance()).isEqualTo(new GridCellDTO(1, 0));
        assertThat(body.getShelves().getFirst().getStoragePlaces())
                .containsExactly(new ShelfSlotDTO("A-01", 1, 1, 2));
        assertThat(body.getBeacons()).containsExactly(new NavNodeDTO("T1", "TARGET", null, null, "MOCK-T1", "A-01"));
    }

    @Test
    void saveFloorplan_returns400_onValidationError() throws Exception {
        when(floorplanService.saveFloorplan(eq("MA1"), any())).thenThrow(new IllegalArgumentException("bad tile"));

        mockMvc.perform(put("/api/warehouses/MA1/floorplan").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("bad tile"));
    }

    @Test
    void saveFloorplan_returns409_onConflict() throws Exception {
        when(floorplanService.saveFloorplan(eq("MA1"), any())).thenThrow(new IllegalStateException("stale"));

        mockMvc.perform(put("/api/warehouses/MA1/floorplan").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("stale"));
    }

    @Test
    void beacons_getAndPut() throws Exception {
        BeaconConfigDTO config = new BeaconConfigDTO("MA1", 3,
                List.of(new NavNodeDTO("R1", "ROUTING", 1.5, 1.5, "MOCK-R1", null)));
        when(floorplanService.getBeacons("MA1")).thenReturn(config);
        when(floorplanService.saveBeacons(eq("MA1"), any())).thenReturn(config);

        mockMvc.perform(get("/api/warehouses/MA1/beacons"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.beacons[0].beaconId").value("MOCK-R1"));
        mockMvc.perform(put("/api/warehouses/MA1/beacons").contentType(MediaType.APPLICATION_JSON).content("""
                        {"version":2,"beacons":[{"code":"R1","type":"ROUTING","x":1.5,"y":1.5}]}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(3));

        ArgumentCaptor<BeaconConfigDTO> captor = ArgumentCaptor.forClass(BeaconConfigDTO.class);
        verify(floorplanService).saveBeacons(eq("MA1"), captor.capture());
        assertThat(captor.getValue().getVersion()).isEqualTo(2);
        assertThat(captor.getValue().getBeacons()).hasSize(1);
    }
}
