package com.vanokal0.warehouse_backend.controllers;

import com.vanokal0.warehouse_backend.dto.GridCellDTO;
import com.vanokal0.warehouse_backend.dto.RouteDTO;
import com.vanokal0.warehouse_backend.dto.RouteDestinationDTO;
import com.vanokal0.warehouse_backend.dto.RouteNodeDTO;
import com.vanokal0.warehouse_backend.services.NoRouteException;
import com.vanokal0.warehouse_backend.services.WarehouseRouteService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.NoSuchElementException;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class WarehouseRouteControllerTest {

    @Mock
    private WarehouseRouteService warehouseRouteService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new WarehouseRouteController(warehouseRouteService))
                .setControllerAdvice(new SpotPointerExceptionHandler())
                .build();
    }

    @Test
    void returnsOrderedPath_fromBeacon() throws Exception {
        when(warehouseRouteService.findRoute("MA1", "R1", "T1")).thenReturn(new RouteDTO("MA1", 3, "R1", "T1", 7.0,
                List.of(new RouteNodeDTO("R1", "ROUTING", 0.5, 0.5, 0.0),
                        new RouteNodeDTO("T1", "TARGET", 3.5, 4.5, 7.0)),
                RouteDTO.MODE_FLOORPLAN, null));

        mockMvc.perform(get("/api/warehouses/MA1/route").param("from", "R1").param("to", "T1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCost").value(7.0))
                .andExpect(jsonPath("$.mapVersion").value(3))
                .andExpect(jsonPath("$.path[0].code").value("R1"))
                .andExpect(jsonPath("$.path[1].x").value(3.5))
                .andExpect(jsonPath("$.path[1].cost").value(7.0));
    }

    @Test
    void unknownNode_returnsProblem404() throws Exception {
        when(warehouseRouteService.findRoute("MA1", "R1", "X9")).thenThrow(new NoSuchElementException("Node X9 not found"));

        mockMvc.perform(get("/api/warehouses/MA1/route").param("from", "R1").param("to", "X9"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Node X9 not found"));
    }

    @Test
    void missingFloorplan_returnsProblem404() throws Exception {
        when(warehouseRouteService.findRoute(eq("MA2"), isNull(), eq("T1")))
                .thenThrow(new NoSuchElementException("Floorplan for warehouse MA2 is not configured."));

        mockMvc.perform(get("/api/warehouses/MA2/route").param("to", "T1"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Floorplan for warehouse MA2 is not configured."));
    }

    @Test
    void floorplanRoute_withoutFrom_returnsModeAndDestination() throws Exception {
        when(warehouseRouteService.findRoute(eq("MA1"), isNull(), eq("T1"))).thenReturn(new RouteDTO("MA1", 0,
                "ENTRANCE", "T1", 9.0,
                List.of(new RouteNodeDTO("ENTRANCE", "ENTRANCE", 8.5, 4.5, 0.0),
                        new RouteNodeDTO("WP1", "WAYPOINT", 3.5, 4.5, 5.0),
                        new RouteNodeDTO("T1", "TARGET", 1.5, 2.5, 9.0)),
                RouteDTO.MODE_FLOORPLAN, new RouteDestinationDTO("T1", "P1", "MA1-1", "S1", 0,
                new GridCellDTO(1, 1), new GridCellDTO(1, 2))));

        mockMvc.perform(get("/api/warehouses/MA1/route").param("to", "T1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("FLOORPLAN"))
                .andExpect(jsonPath("$.fromNodeCode").value("ENTRANCE"))
                .andExpect(jsonPath("$.path[1].type").value("WAYPOINT"))
                .andExpect(jsonPath("$.path[2].code").value("T1"))
                .andExpect(jsonPath("$.destination.storagePlaceCode").value("P1"))
                .andExpect(jsonPath("$.destination.slot.x").value(1))
                .andExpect(jsonPath("$.destination.access.y").value(2));
    }

    @Test
    void unreachableFloorplanDestination_returnsProblem422_withReason() throws Exception {
        when(warehouseRouteService.findRoute(eq("MA1"), isNull(), eq("T3"))).thenThrow(new NoRouteException(
                "blocked", "ENTRANCE", "T3", NoRouteException.Reason.UNREACHABLE, "P3"));

        mockMvc.perform(get("/api/warehouses/MA1/route").param("to", "T3"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.title").value("No route"))
                .andExpect(jsonPath("$.reason").value("UNREACHABLE"))
                .andExpect(jsonPath("$.storagePlaceCode").value("P3"))
                .andExpect(jsonPath("$.fromNodeCode").value("ENTRANCE"));
    }

    @Test
    void missingParam_returnsProblem400() throws Exception {
        when(warehouseRouteService.findRoute(eq("MA1"), isNull(), isNull()))
                .thenThrow(new IllegalArgumentException("from and to are required"));

        mockMvc.perform(get("/api/warehouses/MA1/route"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }
}
