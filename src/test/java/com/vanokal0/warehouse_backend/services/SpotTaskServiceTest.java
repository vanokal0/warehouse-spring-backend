package com.vanokal0.warehouse_backend.services;

import com.vanokal0.warehouse_backend.dto.SpotTaskCompleteDTO;
import com.vanokal0.warehouse_backend.dto.SpotTaskCreateDTO;
import com.vanokal0.warehouse_backend.dto.SpotTaskDTO;
import com.vanokal0.warehouse_backend.dto.SpotTaskGuestAccessDTO;
import com.vanokal0.warehouse_backend.dto.SpotTaskGuestCompleteDTO;
import com.vanokal0.warehouse_backend.dto.SpotTaskGuestDelegateDTO;
import com.vanokal0.warehouse_backend.dto.SpotTaskStartDTO;
import com.vanokal0.warehouse_backend.mappers.SpotTaskMapper;
import com.vanokal0.warehouse_backend.model.*;
import com.vanokal0.warehouse_backend.repositories.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;

import static com.vanokal0.warehouse_backend.TestFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SpotTaskServiceTest {

    @Mock private SpotTaskRepository spotTaskRepository;
    @Mock private WarehouseRepository warehouseRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private ConcreteProductRepository concreteProductRepository;
    @Mock private OrderProductRepository orderProductRepository;
    @Mock private StoragePlaceRepository storagePlaceRepository;
    @Mock private LotBookingRepository lotBookingRepository;
    @Mock private EmployeeRepository employeeRepository;
    @Mock private ProductPlacementRepository productPlacementRepository;
    @Mock private ProductShipmentRepository productShipmentRepository;
    @Mock private NavNodeRepository navNodeRepository;
    @Mock private ProductPlacementService productPlacementService;
    @Mock private ProductShipmentService productShipmentService;
    @Mock private ActionLogService actionLogService;

    private SpotTaskService service;
    private Warehouse warehouse;
    private Room room;
    private ConcreteProduct milk;
    private OrderProduct orderProduct;
    private Employee operator;
    private LotBooking booking;
    // Storage place A-01 in room MA1-1, linked to TARGET node T1 of the MA1 map.
    private StoragePlace place;
    private NavNode node;

    @BeforeEach
    void setUp() {
        service = new SpotTaskService(spotTaskRepository, warehouseRepository, orderRepository, concreteProductRepository,
                orderProductRepository, storagePlaceRepository, lotBookingRepository, employeeRepository,
                productPlacementRepository, productShipmentRepository, navNodeRepository, productPlacementService,
                productShipmentService, new SpotTaskMapper(), actionLogService);
        warehouse = warehouse(1, "MA1", "Addr", true);
        room = room(3, "MA1-1", warehouse, true);
        place = storagePlace(20, "A-01", room, true);
        WarehouseMap map = new WarehouseMap();
        map.setWarehouse(warehouse);
        node = new NavNode();
        node.setCode("T1");
        node.setNodeType(NavNodeType.TARGET);
        node.setWarehouseMap(map);
        node.setStoragePlace(place);
        when(storagePlaceRepository.findByCode("A-01")).thenReturn(Optional.of(place));
        when(navNodeRepository.findByStoragePlace(place)).thenReturn(Optional.of(node));
        when(navNodeRepository.findByStoragePlaceIn(List.of(place))).thenReturn(List.of(node));
        milk = concreteProduct(5, "Milk");
        Order order = order(9, "O-1", "CREATED");
        orderProduct = orderProduct(10, order, milk, 10);
        operator = employee(117, "Olena", "Operator", "Operator", warehouse, true);
        booking = new LotBooking();
        booking.setBookingNumber("LB-1");
        booking.setParkingLot(parkingLot(50, "D1-1T", dock(60, "D1", warehouse, true), "Truck", true));

        when(warehouseRepository.findByNumber("MA1")).thenReturn(Optional.of(warehouse));
        when(lotBookingRepository.findByBookingNumber("LB-1")).thenReturn(Optional.of(booking));
        when(orderRepository.findByOrderNumber("O-1")).thenReturn(Optional.of(order));
        when(concreteProductRepository.findByProductName("Milk")).thenReturn(Optional.of(milk));
        when(orderProductRepository.findByConcreteProductAndOrder(milk, order)).thenReturn(Optional.of(orderProduct));
        when(orderProductRepository.findWithLockById(10)).thenReturn(Optional.of(orderProduct));
        when(employeeRepository.findById(117)).thenReturn(Optional.of(operator));
        when(spotTaskRepository.save(any())).thenAnswer(inv -> {
            SpotTask t = inv.getArgument(0);
            if (t.getId() == null) t.setId(77);
            if (t.getVersion() == null) t.setVersion(0);
            return t;
        });
        when(spotTaskRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    private static SpotTaskCreateDTO placementDto(int quantity) {
        return new SpotTaskCreateDTO("placement", "MA1", "O-1", "Milk", quantity, null, null, null, "LB-1", null);
    }

    private static SpotTaskCreateDTO shipmentDto(int quantity, String sourcePlacement) {
        return new SpotTaskCreateDTO("SHIPMENT", null, "O-1", "Milk", quantity, null, null, sourcePlacement, "LB-1", null);
    }

    private static ProductPlacement placement(int id, String number, OrderProduct op, StoredProduct stock) {
        ProductPlacement p = new ProductPlacement();
        p.setId(id);
        p.setPlacementNumber(number);
        p.setOrderProduct(op);
        p.setStoredProduct(stock);
        p.setProductQuantity(stock.getProductQuantity());
        return p;
    }

    private StoredProduct stock(int id, int quantity) {
        StoredProduct sp = new StoredProduct();
        sp.setId(id);
        sp.setRoom(room);
        sp.setConcreteProduct(milk);
        sp.setProductQuantity(quantity);
        return sp;
    }

    // Stock stored at the mapped place A-01.
    private StoredProduct mappedStock(int id, int quantity) {
        StoredProduct sp = stock(id, quantity);
        sp.setStoragePlace(place);
        return sp;
    }

    private SpotTask shipmentTask(StoredProduct source) {
        SpotTask task = pendingTask(null);
        task.setTaskType(SpotTaskType.SHIPMENT);
        task.setSourceStoredProduct(source);
        task.setRoom(room);
        task.setStoragePlace(place);
        return task;
    }

    private static ProductShipment shipment(StoredProduct stock, int quantity) {
        ProductShipment s = new ProductShipment();
        s.setStoredProduct(stock);
        s.setProductQuantity(quantity);
        return s;
    }

    private SpotTask pendingTask(Employee assignee) {
        SpotTask task = new SpotTask();
        task.setId(77);
        task.setTaskNumber("ST-100001");
        task.setTaskType(SpotTaskType.PLACEMENT);
        task.setStatus(SpotTaskStatus.PENDING);
        task.setWarehouse(warehouse);
        task.setOrderProduct(orderProduct);
        task.setQuantity(4);
        task.setLotBooking(booking);
        task.setAssignedEmployee(assignee);
        task.setCreatedAt(Instant.parse("2026-12-04T10:00:00Z"));
        task.setVersion(0);
        when(spotTaskRepository.findWithLockByTaskNumber("ST-100001")).thenReturn(Optional.of(task));
        when(spotTaskRepository.findByTaskNumber("ST-100001")).thenReturn(Optional.of(task));
        return task;
    }

    @Nested
    class CreatePlacement {
        @Test
        void createsWarehouseLevelPendingTask_withoutRoomOrPlace_withoutTouchingStock() {
            SpotTaskDTO result = service.create(placementDto(4));

            assertThat(result.getType()).isEqualTo("PLACEMENT");
            assertThat(result.getStatus()).isEqualTo("PENDING");
            assertThat(result.getTaskNumber()).matches("ST-\\d{6}");
            assertThat(result.getWarehouseNumber()).isEqualTo("MA1");
            assertThat(result.getOrderNumber()).isEqualTo("O-1");
            assertThat(result.getProduct()).isEqualTo("Milk");
            assertThat(result.getQuantity()).isEqualTo(4);
            assertThat(result.getOrderedQuantity()).isEqualTo(10);
            assertThat(result.getRoomNumber()).isNull();
            assertThat(result.getStoragePlaceCode()).isNull();
            assertThat(result.getTargetNodeCode()).isNull();
            assertThat(result.getLotBookingNumber()).isEqualTo("LB-1");
            assertThat(result.getLotNumber()).isEqualTo("D1-1T");
            assertThat(result.getAssignedEmployeeId()).isNull();
            assertThat(result.getPlacementNumber()).isNull();
            verify(actionLogService).logAction(eq(110), eq("CREATE"), eq("SpotTask"), eq(77), isNull(), anyMap());
            verifyNoInteractions(productPlacementService);
            verify(productPlacementRepository, never()).save(any());
            verify(productShipmentRepository, never()).save(any());
        }

        @Test
        void rejectsQuantityAboveRemaining_countingPlacementsAndOpenTasks() {
            when(productPlacementRepository.findByOrderProduct(orderProduct))
                    .thenReturn(List.of(placement(1, "PL-1", orderProduct, stock(40, 6))));
            when(spotTaskRepository.sumQuantityByOrderProduct(eq(orderProduct), eq(SpotTaskType.PLACEMENT), anyCollection()))
                    .thenReturn(3);

            assertThatThrownBy(() -> service.create(placementDto(2)))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("remaining quantity to place (1");
            verify(spotTaskRepository, never()).save(any());
        }

        @Test
        void requiresWarehouseAndBooking_andRejectsRoomOrPlace() {
            SpotTaskCreateDTO noWarehouse = placementDto(1);
            noWarehouse.setWarehouseNumber(null);
            assertThatThrownBy(() -> service.create(noWarehouse))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("warehouseNumber");

            SpotTaskCreateDTO noBooking = placementDto(1);
            noBooking.setLotBookingNumber(" ");
            assertThatThrownBy(() -> service.create(noBooking))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("lotBookingNumber");

            SpotTaskCreateDTO withRoom = placementDto(1);
            withRoom.setRoomNumber("MA1-1");
            assertThatThrownBy(() -> service.create(withRoom))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("selects the storage place");

            SpotTaskCreateDTO withPlace = placementDto(1);
            withPlace.setStoragePlaceCode("A-01");
            assertThatThrownBy(() -> service.create(withPlace)).isInstanceOf(IllegalArgumentException.class);

            SpotTaskCreateDTO unknownWarehouse = placementDto(1);
            unknownWarehouse.setWarehouseNumber("MA404");
            assertThatThrownBy(() -> service.create(unknownWarehouse)).isInstanceOf(NoSuchElementException.class);
            verify(spotTaskRepository, never()).save(any());
        }

        @Test
        void rejectsBookingOfAnotherWarehouse() {
            booking.setParkingLot(parkingLot(51, "D9-1T", dock(61, "D9", warehouse(2, "MA2", "A", true), true), "Truck", true));

            assertThatThrownBy(() -> service.create(placementDto(1)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("belongs to warehouse MA2");
        }

        @Test
        void rejectsAssigneeFromAnotherWarehouse() {
            Employee foreign = employee(200, "Ivan", "Other", "Operator", warehouse(2, "MA2", "A", true), true);
            when(employeeRepository.findById(200)).thenReturn(Optional.of(foreign));
            SpotTaskCreateDTO dto = placementDto(1);
            dto.setAssignedEmployeeId(200);

            assertThatThrownBy(() -> service.create(dto))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("does not work in warehouse MA1");
        }

        @Test
        void rejectsInvalidTypeAndUnknownOrder() {
            SpotTaskCreateDTO badType = placementDto(1);
            badType.setType("MOVE");
            assertThatThrownBy(() -> service.create(badType)).isInstanceOf(IllegalArgumentException.class);

            SpotTaskCreateDTO unknownOrder = placementDto(1);
            unknownOrder.setOrderNumber("O-404");
            assertThatThrownBy(() -> service.create(unknownOrder)).isInstanceOf(NoSuchElementException.class);
        }
    }

    @Nested
    class CreateShipment {
        @Test
        void autoSelectsMappedSourceStock_andExposesItsPickPlaceAndTargetNode() {
            StoredProduct unmapped = stock(39, 10);
            StoredProduct full = mappedStock(40, 3);
            StoredProduct batch = mappedStock(41, 7);
            ProductPlacement p0 = placement(0, "PL-0", orderProduct, unmapped);
            ProductPlacement p1 = placement(1, "PL-1", orderProduct, full);
            ProductPlacement p2 = placement(2, "PL-2", orderProduct, batch);
            when(productPlacementRepository.findByOrderProduct(orderProduct)).thenReturn(List.of(p2, p1, p0));
            when(productShipmentRepository.findByOrderProduct(orderProduct)).thenReturn(List.of(shipment(full, 3)));
            when(productPlacementRepository.findByStoredProductIn(List.of(batch))).thenReturn(List.of(p2));

            SpotTaskDTO result = service.create(shipmentDto(5, null));

            assertThat(result.getType()).isEqualTo("SHIPMENT");
            assertThat(result.getSourcePlacementNumber()).isEqualTo("PL-2");
            assertThat(result.getRoomNumber()).isEqualTo("MA1-1");
            assertThat(result.getStoragePlaceCode()).isEqualTo("A-01");
            assertThat(result.getTargetNodeCode()).isEqualTo("T1");
            assertThat(result.getLotBookingNumber()).isEqualTo("LB-1");
            ArgumentCaptor<SpotTask> saved = ArgumentCaptor.forClass(SpotTask.class);
            verify(spotTaskRepository).save(saved.capture());
            assertThat(saved.getValue().getSourceStoredProduct()).isSameAs(batch);
            assertThat(saved.getValue().getStoragePlace()).isSameAs(place);
        }

        @Test
        void neverSelectsStockWithoutMappedPlace() {
            StoredProduct unmapped = stock(39, 10);
            when(productPlacementRepository.findByOrderProduct(orderProduct))
                    .thenReturn(List.of(placement(1, "PL-1", orderProduct, unmapped)));
            when(productPlacementRepository.findByPlacementNumber("PL-1"))
                    .thenReturn(Optional.of(placement(1, "PL-1", orderProduct, unmapped)));

            assertThatThrownBy(() -> service.create(shipmentDto(1, null)))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("No stock of Milk");
            assertThatThrownBy(() -> service.create(shipmentDto(1, "PL-1")))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("not at a storage place");

            // a place whose node is not a TARGET of the warehouse map does not count as mapped
            unmapped.setStoragePlace(place);
            node.setNodeType(NavNodeType.ROUTING);
            assertThatThrownBy(() -> service.create(shipmentDto(1, "PL-1")))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("not at a storage place");
            verify(spotTaskRepository, never()).save(any());
        }

        @Test
        void requiresLotBooking() {
            SpotTaskCreateDTO noBooking = shipmentDto(1, null);
            noBooking.setLotBookingNumber(" ");

            assertThatThrownBy(() -> service.create(noBooking))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("lotBookingNumber");
        }

        @Test
        void explicitSource_rejectsWhenNotEnoughAvailable() {
            orderProduct.setProductQuantity(20);
            StoredProduct batch = mappedStock(41, 10);
            when(productPlacementRepository.findByPlacementNumber("PL-2"))
                    .thenReturn(Optional.of(placement(2, "PL-2", orderProduct, batch)));
            when(productShipmentRepository.findByOrderProduct(orderProduct)).thenReturn(List.of(shipment(batch, 4)));
            when(spotTaskRepository.sumQuantityBySourceStoredProduct(eq(batch), anyCollection())).thenReturn(3);

            assertThatThrownBy(() -> service.create(shipmentDto(4, "PL-2")))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("only 3");
        }

        @Test
        void rejectsSourceFromAnotherOrderProduct_andUnplacedProduct() {
            OrderProduct other = orderProduct(11, order(8, "O-2", "STORED"), milk, 5);
            when(productPlacementRepository.findByPlacementNumber("PL-9"))
                    .thenReturn(Optional.of(placement(9, "PL-9", other, mappedStock(49, 5))));
            assertThatThrownBy(() -> service.create(shipmentDto(1, "PL-9")))
                    .isInstanceOf(IllegalArgumentException.class);

            assertThatThrownBy(() -> service.create(shipmentDto(1, null)))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("has not been placed");
        }

        @Test
        void validatesWarehouseAndPickPlaceAgainstSourceStock() {
            StoredProduct batch = mappedStock(41, 7);
            when(productPlacementRepository.findByOrderProduct(orderProduct))
                    .thenReturn(List.of(placement(2, "PL-2", orderProduct, batch)));
            SpotTaskCreateDTO otherWarehouse = shipmentDto(1, null);
            otherWarehouse.setWarehouseNumber("MA2");
            assertThatThrownBy(() -> service.create(otherWarehouse))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("warehouse MA1, not MA2");

            SpotTaskCreateDTO wrongPlace = shipmentDto(1, null);
            wrongPlace.setStoragePlaceCode("b-01");
            assertThatThrownBy(() -> service.create(wrongPlace))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("at storage place A-01, not B-01");

            SpotTaskCreateDTO samePlace = shipmentDto(1, null);
            samePlace.setStoragePlaceCode(" a-01 ");
            assertThat(service.create(samePlace).getStoragePlaceCode()).isEqualTo("A-01");
        }

        @Test
        void rejectsQuantityAboveRemainingToShip() {
            when(productShipmentRepository.findByOrderProduct(orderProduct)).thenReturn(List.of(shipment(stock(40, 10), 8)));

            assertThatThrownBy(() -> service.create(shipmentDto(3, null)))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("remaining quantity to ship (2");
        }
    }

    @Nested
    class Start {
        @Test
        void claimsPendingTask() {
            SpotTask task = pendingTask(null);

            SpotTaskDTO result = service.start("ST-100001", new SpotTaskStartDTO(117));

            assertThat(result.getStatus()).isEqualTo("IN_PROGRESS");
            assertThat(result.getAssignedEmployeeId()).isEqualTo(117);
            assertThat(result.getAssignedEmployeeName()).isEqualTo("Olena Operator");
            assertThat(result.getStartedAt()).isNotNull();
            verify(spotTaskRepository).saveAndFlush(task);
            @SuppressWarnings("unchecked")
            ArgumentCaptor<Map<String, Object>> prev = ArgumentCaptor.forClass(Map.class);
            verify(actionLogService).logAction(eq(117), eq("UPDATE"), eq("SpotTask"), eq(77), prev.capture(), anyMap());
            assertThat(prev.getValue()).containsEntry("status", "PENDING");
        }

        @Test
        void preAssignedTask_canBeStartedByAssignee_only() {
            pendingTask(operator);
            Employee colleague = employee(118, "Petro", "Second", "Operator", warehouse, true);
            when(employeeRepository.findById(118)).thenReturn(Optional.of(colleague));

            assertThatThrownBy(() -> service.start("ST-100001", new SpotTaskStartDTO(118)))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("assigned to another employee");

            assertThat(service.start("ST-100001", new SpotTaskStartDTO(117)).getStatus()).isEqualTo("IN_PROGRESS");
        }

        @Test
        void inProgressTask_isIdempotentForOwner_andConflictForOthers() {
            SpotTask task = pendingTask(operator);
            task.setStatus(SpotTaskStatus.IN_PROGRESS);
            task.setStartedAt(Instant.now());
            Employee colleague = employee(118, "Petro", "Second", "Operator", warehouse, true);
            when(employeeRepository.findById(118)).thenReturn(Optional.of(colleague));

            assertThat(service.start("ST-100001", new SpotTaskStartDTO(117)).getStatus()).isEqualTo("IN_PROGRESS");
            assertThatThrownBy(() -> service.start("ST-100001", new SpotTaskStartDTO(118)))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("already in progress");
            verify(spotTaskRepository, never()).saveAndFlush(any());
            verifyNoInteractions(actionLogService);
        }

        @Test
        void rejectsEmployeeWithAnotherActiveTask() {
            pendingTask(null);
            when(spotTaskRepository.existsByAssignedEmployeeAndStatus(operator, SpotTaskStatus.IN_PROGRESS)).thenReturn(true);

            assertThatThrownBy(() -> service.start("ST-100001", new SpotTaskStartDTO(117)))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("already has a task in progress");
        }

        @Test
        void shipmentTask_requiresSourceStockAtMappedPlace() {
            StoredProduct source = mappedStock(41, 7);
            SpotTask task = shipmentTask(source);
            node.setNodeType(NavNodeType.ROUTING);
            assertThatThrownBy(() -> service.start("ST-100001", new SpotTaskStartDTO(117)))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("recreate the task");

            node.setNodeType(NavNodeType.TARGET);
            source.setStoragePlace(storagePlace(22, "A-02", room, true));
            assertThatThrownBy(() -> service.start("ST-100001", new SpotTaskStartDTO(117)))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("recreate the task");
            verify(spotTaskRepository, never()).saveAndFlush(any());

            source.setStoragePlace(place);
            SpotTaskDTO started = service.start("ST-100001", new SpotTaskStartDTO(117));
            assertThat(started.getStatus()).isEqualTo("IN_PROGRESS");
            assertThat(started.getTargetNodeCode()).isEqualTo("T1");
            assertThat(task.getStatus()).isEqualTo(SpotTaskStatus.IN_PROGRESS);
        }

        @Test
        void validatesEmployeeAndTask() {
            pendingTask(null);
            assertThatThrownBy(() -> service.start("ST-100001", new SpotTaskStartDTO(null)))
                    .isInstanceOf(IllegalArgumentException.class);

            when(employeeRepository.findById(300)).thenReturn(Optional.of(
                    employee(300, "In", "Active", "Operator", warehouse, false)));
            assertThatThrownBy(() -> service.start("ST-100001", new SpotTaskStartDTO(300)))
                    .isInstanceOf(NoSuchElementException.class);

            when(employeeRepository.findById(301)).thenReturn(Optional.of(
                    employee(301, "Far", "Away", "Operator", warehouse(2, "MA2", "A", true), true)));
            assertThatThrownBy(() -> service.start("ST-100001", new SpotTaskStartDTO(301)))
                    .isInstanceOf(IllegalArgumentException.class);

            assertThatThrownBy(() -> service.start("ST-404", new SpotTaskStartDTO(117)))
                    .isInstanceOf(NoSuchElementException.class);
        }
    }

    @Nested
    class Complete {
        private SpotTask task;

        @BeforeEach
        void setUpInProgressTask() {
            task = pendingTask(operator);
            task.setStatus(SpotTaskStatus.IN_PROGRESS);
            task.setStartedAt(Instant.parse("2026-12-04T10:05:00Z"));
            when(productPlacementService.createPlacementAt(any(), any(), any(), any(), anyInt())).thenAnswer(inv -> {
                ProductPlacement p = placement(500, "PL-500", inv.getArgument(0), stock(90, inv.getArgument(4)));
                p.getStoredProduct().setStoragePlace(inv.getArgument(1));
                return p;
            });
        }

        @Test
        void createsPlacementAtScannedPlace_andCompletesTask() {
            SpotTaskDTO result = service.complete("ST-100001", new SpotTaskCompleteDTO(117, " a-01 "));

            verify(orderProductRepository).findWithLockById(10);
            verify(productPlacementService).createPlacementAt(orderProduct, place, booking, operator, 4);
            assertThat(result.getStatus()).isEqualTo("COMPLETED");
            assertThat(result.getCompletedAt()).isNotNull();
            assertThat(result.getPlacementNumber()).isEqualTo("PL-500");
            assertThat(result.getRoomNumber()).isEqualTo("MA1-1");
            assertThat(result.getStoragePlaceCode()).isEqualTo("A-01");
            assertThat(result.getTargetNodeCode()).isEqualTo("T1");
            verify(spotTaskRepository).saveAndFlush(task);
            @SuppressWarnings("unchecked")
            ArgumentCaptor<Map<String, Object>> next = ArgumentCaptor.forClass(Map.class);
            verify(actionLogService).logAction(eq(117), eq("UPDATE"), eq("SpotTask"), eq(77), anyMap(), next.capture());
            assertThat(next.getValue()).containsEntry("status", "COMPLETED").containsEntry("placementNumber", "PL-500");
        }

        @Test
        void repeatedCompletion_isIdempotentForSamePlace_andConflictOtherwise() {
            service.complete("ST-100001", new SpotTaskCompleteDTO(117, "A-01"));

            assertThat(service.complete("ST-100001", new SpotTaskCompleteDTO(117, "A-01")).getPlacementNumber())
                    .isEqualTo("PL-500");
            StoragePlace otherPlace = storagePlace(22, "A-02", room, true);
            when(storagePlaceRepository.findByCode("A-02")).thenReturn(Optional.of(otherPlace));
            assertThatThrownBy(() -> service.complete("ST-100001", new SpotTaskCompleteDTO(117, "A-02")))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("already completed");
            verify(productPlacementService, times(1)).createPlacementAt(any(), any(), any(), any(), anyInt());
        }

        @Test
        void rejectsQuantityConflict_whenPlacedSinceTaskCreation() {
            when(productPlacementRepository.findByOrderProduct(orderProduct))
                    .thenReturn(List.of(placement(1, "PL-1", orderProduct, stock(40, 7))));

            assertThatThrownBy(() -> service.complete("ST-100001", new SpotTaskCompleteDTO(117, "A-01")))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("remaining quantity to place (3");
            verifyNoInteractions(productPlacementService);
            assertThat(task.getStatus()).isEqualTo(SpotTaskStatus.IN_PROGRESS);
        }

        @Test
        void requiresInProgressTaskOwnedByCaller() {
            Employee colleague = employee(118, "Petro", "Second", "Operator", warehouse, true);
            when(employeeRepository.findById(118)).thenReturn(Optional.of(colleague));
            assertThatThrownBy(() -> service.complete("ST-100001", new SpotTaskCompleteDTO(118, "A-01")))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("another employee");

            task.setStatus(SpotTaskStatus.PENDING);
            assertThatThrownBy(() -> service.complete("ST-100001", new SpotTaskCompleteDTO(117, "A-01")))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("must be started");
            verifyNoInteractions(productPlacementService);
        }

        @Test
        void validatesRequestFields() {
            assertThatThrownBy(() -> service.complete("ST-100001", new SpotTaskCompleteDTO(null, "A-01")))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("employeeId");
            assertThatThrownBy(() -> service.complete("ST-100001", new SpotTaskCompleteDTO(117, " ")))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("storagePlaceCode");
            assertThatThrownBy(() -> service.complete("ST-100001", null))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        void validatesPlaceWarehouseRoomAndTargetNode() {
            assertThatThrownBy(() -> service.complete("ST-100001", new SpotTaskCompleteDTO(117, "Z-99")))
                    .isInstanceOf(NoSuchElementException.class);

            Room foreignRoom = room(8, "MA2-1", warehouse(2, "MA2", "A", true), true);
            when(storagePlaceRepository.findByCode("F-01")).thenReturn(Optional.of(storagePlace(30, "F-01", foreignRoom, true)));
            assertThatThrownBy(() -> service.complete("ST-100001", new SpotTaskCompleteDTO(117, "F-01")))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not in warehouse MA1");

            room.setProductType(productType("Tools"));
            assertThatThrownBy(() -> service.complete("ST-100001", new SpotTaskCompleteDTO(117, "A-01")))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("does not store");
            room.setProductType(productType("Food"));

            room.setIsActive(false);
            assertThatThrownBy(() -> service.complete("ST-100001", new SpotTaskCompleteDTO(117, "A-01")))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not active");
            room.setIsActive(true);

            node.setNodeType(NavNodeType.ROUTING);
            assertThatThrownBy(() -> service.complete("ST-100001", new SpotTaskCompleteDTO(117, "A-01")))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("TARGET node");

            when(navNodeRepository.findByStoragePlace(place)).thenReturn(Optional.empty());
            assertThatThrownBy(() -> service.complete("ST-100001", new SpotTaskCompleteDTO(117, "A-01")))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("TARGET node");
            verifyNoInteractions(productPlacementService);
        }
    }

    @Nested
    class CompleteShipment {
        private SpotTask task;
        private StoredProduct source;

        @BeforeEach
        void setUpInProgressShipment() {
            source = mappedStock(41, 7);
            task = shipmentTask(source);
            task.setAssignedEmployee(operator);
            task.setStatus(SpotTaskStatus.IN_PROGRESS);
            task.setStartedAt(Instant.parse("2026-12-04T10:05:00Z"));
            when(productPlacementRepository.findByStoredProductIn(List.of(source)))
                    .thenReturn(List.of(placement(2, "PL-2", orderProduct, source)));
            when(productShipmentService.createShipmentFrom(any(), any(), any(), any(), anyInt())).thenAnswer(inv -> {
                ProductShipment s = shipment(inv.getArgument(1), inv.getArgument(4));
                s.setShipmentNumber("SH-500");
                return s;
            });
        }

        @Test
        void shipsFromSourceStock_atScannedSourcePlace_andCompletesTask() {
            SpotTaskDTO result = service.complete("ST-100001", new SpotTaskCompleteDTO(117, " a-01 "));

            verify(orderProductRepository).findWithLockById(10);
            verify(productShipmentService).createShipmentFrom(orderProduct, source, booking, operator, 4);
            verifyNoInteractions(productPlacementService);
            assertThat(result.getStatus()).isEqualTo("COMPLETED");
            assertThat(result.getCompletedAt()).isNotNull();
            assertThat(result.getShipmentNumber()).isEqualTo("SH-500");
            assertThat(result.getPlacementNumber()).isNull();
            assertThat(result.getSourcePlacementNumber()).isEqualTo("PL-2");
            assertThat(result.getStoragePlaceCode()).isEqualTo("A-01");
            assertThat(result.getTargetNodeCode()).isEqualTo("T1");
            verify(spotTaskRepository).saveAndFlush(task);
            @SuppressWarnings("unchecked")
            ArgumentCaptor<Map<String, Object>> next = ArgumentCaptor.forClass(Map.class);
            verify(actionLogService).logAction(eq(117), eq("UPDATE"), eq("SpotTask"), eq(77), anyMap(), next.capture());
            assertThat(next.getValue()).containsEntry("status", "COMPLETED").containsEntry("shipmentNumber", "SH-500");
        }

        @Test
        void repeatedCompletion_isIdempotentForSamePlace_andConflictOtherwise() {
            service.complete("ST-100001", new SpotTaskCompleteDTO(117, "A-01"));

            assertThat(service.complete("ST-100001", new SpotTaskCompleteDTO(117, "A-01")).getShipmentNumber())
                    .isEqualTo("SH-500");
            assertThatThrownBy(() -> service.complete("ST-100001", new SpotTaskCompleteDTO(117, "A-02")))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("already completed");
            verify(productShipmentService, times(1)).createShipmentFrom(any(), any(), any(), any(), anyInt());
        }

        @Test
        void rejectsScannedPlaceOtherThanSource() {
            assertThatThrownBy(() -> service.complete("ST-100001", new SpotTaskCompleteDTO(117, "A-02")))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("does not match the task source place A-01");
            verifyNoInteractions(productShipmentService);
            assertThat(task.getStatus()).isEqualTo(SpotTaskStatus.IN_PROGRESS);
        }

        @Test
        void rejectsWhenSourceStockMovedOrPlaceUnmapped() {
            source.setStoragePlace(storagePlace(22, "A-02", room, true));
            assertThatThrownBy(() -> service.complete("ST-100001", new SpotTaskCompleteDTO(117, "A-01")))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("recreate the task");

            source.setStoragePlace(place);
            when(navNodeRepository.findByStoragePlace(place)).thenReturn(Optional.empty());
            assertThatThrownBy(() -> service.complete("ST-100001", new SpotTaskCompleteDTO(117, "A-01")))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("recreate the task");
            verifyNoInteractions(productShipmentService);
        }

        @Test
        void rejectsQuantityConflict_whenShippedSinceTaskCreation() {
            when(productShipmentRepository.findByOrderProduct(orderProduct))
                    .thenReturn(List.of(shipment(stock(40, 8), 8)));

            assertThatThrownBy(() -> service.complete("ST-100001", new SpotTaskCompleteDTO(117, "A-01")))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("remaining quantity to ship (2");
            verifyNoInteractions(productShipmentService);
        }

        @Test
        void rejectsWhenSourceStockHasLessOnHand() {
            when(productShipmentRepository.findByStoredProduct(source)).thenReturn(List.of(shipment(source, 5)));

            assertThatThrownBy(() -> service.complete("ST-100001", new SpotTaskCompleteDTO(117, "A-01")))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("has only 2 unit(s) left");
            verifyNoInteractions(productShipmentService);
            assertThat(task.getStatus()).isEqualTo(SpotTaskStatus.IN_PROGRESS);
        }

        @Test
        void requiresTaskOwnedByCaller() {
            Employee colleague = employee(118, "Petro", "Second", "Operator", warehouse, true);
            when(employeeRepository.findById(118)).thenReturn(Optional.of(colleague));

            assertThatThrownBy(() -> service.complete("ST-100001", new SpotTaskCompleteDTO(118, "A-01")))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("another employee");
            verifyNoInteractions(productShipmentService);
        }
    }

    @Nested
    class GuestAccess {
        private SpotTask task;

        @BeforeEach
        void setUpPendingTask() {
            task = pendingTask(null);
            when(spotTaskRepository.findWithLockByGuestTokenHash(anyString())).thenAnswer(inv ->
                    Optional.ofNullable(inv.getArgument(0).equals(task.getGuestTokenHash()) ? task : null));
            when(spotTaskRepository.findByGuestTokenHash(anyString())).thenAnswer(inv ->
                    Optional.ofNullable(inv.getArgument(0).equals(task.getGuestTokenHash()) ? task : null));
            when(productPlacementService.createPlacementAt(any(), any(), any(), any(), anyInt())).thenAnswer(inv ->
                    placement(500, "PL-500", inv.getArgument(0), stock(90, inv.getArgument(4))));
            when(productShipmentService.createShipmentFrom(any(), any(), any(), any(), anyInt())).thenAnswer(inv -> {
                ProductShipment s = shipment(inv.getArgument(1), inv.getArgument(4));
                s.setShipmentNumber("SH-500");
                return s;
            });
        }

        private String delegate() {
            return service.delegateToGuest("ST-100001", new SpotTaskGuestDelegateDTO(117, " Guest Driver ", null))
                    .getAccessToken();
        }

        @Test
        void delegate_issuesRandomShortLivedToken_andStoresOnlyItsHash() {
            Instant before = Instant.now();
            SpotTaskGuestAccessDTO access = service.delegateToGuest("ST-100001",
                    new SpotTaskGuestDelegateDTO(117, " Guest Driver ", null));

            assertThat(access.getAccessToken()).matches("[A-Za-z0-9_-]{43}");
            assertThat(access.getGuestName()).isEqualTo("Guest Driver");
            assertThat(access.getDelegatedByEmployeeId()).isEqualTo(117);
            assertThat(access.getGuestPath()).isEqualTo("/guest/spot-tasks/ST-100001#token=" + access.getAccessToken());
            assertThat(access.getExpiresAt()).isBetween(before.plusSeconds(30 * 60), Instant.now().plusSeconds(30 * 60));
            assertThat(task.getGuestTokenHash()).isEqualTo(SpotTaskService.hashGuestToken(access.getAccessToken()))
                    .hasSize(64).isNotEqualTo(access.getAccessToken());
            assertThat(task.getGuestDelegatedBy()).isSameAs(operator);
            assertThat(task.getAssignedEmployee()).isNull();
            assertThat(task.getStatus()).isEqualTo(SpotTaskStatus.PENDING);
            @SuppressWarnings("unchecked")
            ArgumentCaptor<Map<String, Object>> next = ArgumentCaptor.forClass(Map.class);
            verify(actionLogService).logAction(eq(117), eq("UPDATE"), eq("SpotTask"), eq(77), anyMap(), next.capture());
            assertThat(next.getValue()).containsEntry("guestName", "Guest Driver")
                    .doesNotContainValue(access.getAccessToken()).doesNotContainValue(task.getGuestTokenHash());

            String reissued = delegate();
            assertThat(reissued).isNotEqualTo(access.getAccessToken());
            assertThatThrownBy(() -> service.guestGet("ST-100001", access.getAccessToken()))
                    .isInstanceOf(GuestAccessDeniedException.class);
            assertThat(service.guestGet("ST-100001", reissued).getGuestName()).isEqualTo("Guest Driver");
        }

        @Test
        void delegate_rejectsIneligibleTasksAndInvalidInput() {
            assertThatThrownBy(() -> service.delegateToGuest("ST-100001", new SpotTaskGuestDelegateDTO(null, "G", null)))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("employeeId");
            assertThatThrownBy(() -> service.delegateToGuest("ST-100001", new SpotTaskGuestDelegateDTO(117, " ", null)))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("guestName");
            assertThatThrownBy(() -> service.delegateToGuest("ST-100001", new SpotTaskGuestDelegateDTO(117, "G", 241)))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("ttlMinutes");

            task.setAssignedEmployee(operator);
            assertThatThrownBy(this::delegate)
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("assigned to employee 117");
            task.setAssignedEmployee(null);

            delegate();
            task.setStatus(SpotTaskStatus.IN_PROGRESS);
            assertThatThrownBy(() -> service.delegateToGuest("ST-100001", new SpotTaskGuestDelegateDTO(117, "Other", null)))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("same guest");
            task.setStatus(SpotTaskStatus.COMPLETED);
            assertThatThrownBy(this::delegate)
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("already completed");
        }

        @Test
        void delegate_rejectsShipmentWithoutMappedSourcePlace() {
            StoredProduct source = mappedStock(41, 7);
            task = shipmentTask(source);
            when(navNodeRepository.findByStoragePlace(place)).thenReturn(Optional.empty());

            assertThatThrownBy(this::delegate)
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("TARGET node");
            assertThat(task.getGuestTokenHash()).isNull();
        }

        @Test
        void guestAccess_rejectsMissingUnknownForeignAndExpiredTokens() {
            String token = delegate();

            assertThatThrownBy(() -> service.guestGet("ST-100001", null))
                    .isInstanceOf(GuestAccessDeniedException.class).hasMessageContaining("required");
            assertThatThrownBy(() -> service.guestGet("ST-100001", token + "x"))
                    .isInstanceOf(GuestAccessDeniedException.class);
            assertThatThrownBy(() -> service.guestStart("ST-999999", token))
                    .isInstanceOf(GuestAccessDeniedException.class);

            task.setGuestTokenExpiresAt(Instant.now().minusSeconds(1));
            assertThatThrownBy(() -> service.guestStart("ST-100001", token))
                    .isInstanceOf(GuestAccessExpiredException.class).hasMessageContaining("expired");
            assertThat(task.getStatus()).isEqualTo(SpotTaskStatus.PENDING);
        }

        @Test
        void guestStart_startsWithoutEmployee_keepsGuestActor_andIsIdempotent() {
            String token = delegate();

            SpotTaskDTO started = service.guestStart("ST-100001", token);

            assertThat(started.getStatus()).isEqualTo("IN_PROGRESS");
            assertThat(started.getAssignedEmployeeId()).isNull();
            assertThat(started.getGuestName()).isEqualTo("Guest Driver");
            assertThat(started.getGuestDelegatedByEmployeeId()).isEqualTo(117);
            assertThat(task.getStartedAt()).isNotNull();
            @SuppressWarnings("unchecked")
            ArgumentCaptor<Map<String, Object>> next = ArgumentCaptor.forClass(Map.class);
            verify(actionLogService, times(2)).logAction(eq(117), eq("UPDATE"), eq("SpotTask"), eq(77), anyMap(),
                    next.capture());
            assertThat(next.getValue()).containsEntry("actor", "GUEST").containsEntry("status", "IN_PROGRESS");

            assertThat(service.guestStart("ST-100001", token).getStatus()).isEqualTo("IN_PROGRESS");
            verify(spotTaskRepository, times(2)).saveAndFlush(task);
        }

        @Test
        void guestStart_rejectsWhenDelegatorNoLongerActive() {
            String token = delegate();
            operator.setIsActive(false);

            assertThatThrownBy(() -> service.guestStart("ST-100001", token))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("no longer active");
            assertThat(task.getStatus()).isEqualTo(SpotTaskStatus.PENDING);
        }

        @Test
        void guestComplete_placement_usesWmsLogic_attributesDelegator_andInvalidatesToken() {
            String token = delegate();
            assertThatThrownBy(() -> service.guestComplete("ST-100001", token, new SpotTaskGuestCompleteDTO("A-01")))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("must be started");
            service.guestStart("ST-100001", token);
            assertThatThrownBy(() -> service.guestComplete("ST-100001", token, new SpotTaskGuestCompleteDTO(" ")))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("storagePlaceCode");

            SpotTaskDTO done = service.guestComplete("ST-100001", token, new SpotTaskGuestCompleteDTO(" a-01 "));

            verify(productPlacementService).createPlacementAt(orderProduct, place, booking, operator, 4);
            assertThat(done.getStatus()).isEqualTo("COMPLETED");
            assertThat(done.getPlacementNumber()).isEqualTo("PL-500");
            assertThat(done.getAssignedEmployeeId()).isNull();
            assertThat(done.getGuestName()).isEqualTo("Guest Driver");
            assertThat(task.getGuestTokenRevokedAt()).isEqualTo(task.getCompletedAt()).isNotNull();

            assertThatThrownBy(() -> service.guestComplete("ST-100001", token, new SpotTaskGuestCompleteDTO("A-01")))
                    .isInstanceOf(GuestAccessExpiredException.class)
                    .satisfies(e -> assertThat(((GuestAccessExpiredException) e).getTaskStatus())
                            .isEqualTo(SpotTaskStatus.COMPLETED));
            assertThatThrownBy(() -> service.guestGet("ST-100001", token)).isInstanceOf(GuestAccessExpiredException.class);
            verify(productPlacementService, times(1)).createPlacementAt(any(), any(), any(), any(), anyInt());
        }

        @Test
        void guestComplete_shipment_shipsFromSourceStock_withSameValidations() {
            StoredProduct source = mappedStock(41, 7);
            task = shipmentTask(source);
            String token = delegate();
            service.guestStart("ST-100001", token);

            assertThatThrownBy(() -> service.guestComplete("ST-100001", token, new SpotTaskGuestCompleteDTO("A-02")))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("does not match");
            SpotTaskDTO done = service.guestComplete("ST-100001", token, new SpotTaskGuestCompleteDTO("A-01"));

            verify(productShipmentService).createShipmentFrom(orderProduct, source, booking, operator, 4);
            assertThat(done.getShipmentNumber()).isEqualTo("SH-500");
            assertThat(task.getGuestTokenRevokedAt()).isNotNull();
        }

        @Test
        void employeeEndpoints_rejectDelegatedTask() {
            String token = delegate();
            assertThatThrownBy(() -> service.start("ST-100001", new SpotTaskStartDTO(117)))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("delegated to guest");

            service.guestStart("ST-100001", token);
            assertThatThrownBy(() -> service.complete("ST-100001", new SpotTaskCompleteDTO(117, "A-01")))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("delegated to guest");
            verifyNoInteractions(productPlacementService);
        }

        @Test
        void revoke_withdrawsPendingDelegationOnly() {
            String token = delegate();

            SpotTaskDTO result = service.revokeGuestAccess("ST-100001", 117);

            assertThat(result.getGuestName()).isNull();
            assertThat(task.getGuestTokenHash()).isNull();
            assertThatThrownBy(() -> service.guestGet("ST-100001", token)).isInstanceOf(GuestAccessDeniedException.class);
            assertThatThrownBy(() -> service.revokeGuestAccess("ST-100001", 117))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("not delegated");

            String second = delegate();
            service.guestStart("ST-100001", second);
            assertThatThrownBy(() -> service.revokeGuestAccess("ST-100001", 117))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("only a PENDING");
        }
    }

    @Nested
    class Read {
        @Test
        @SuppressWarnings("unchecked")
        void list_mapsTasks_andValidatesFilters() {
            SpotTask task = pendingTask(null);
            when(spotTaskRepository.findAll(any(Specification.class), any(Sort.class))).thenReturn(List.of(task));

            List<SpotTaskDTO> result = service.list("MA1", "pending", "PLACEMENT", 117);

            assertThat(result).extracting(SpotTaskDTO::getTaskNumber).containsExactly("ST-100001");
            assertThatThrownBy(() -> service.list(null, "DONE", null, null)).isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        void get_returnsCard_orNotFound() {
            pendingTask(null);
            SpotTaskDTO card = service.get("ST-100001");
            assertThat(card.getWarehouseNumber()).isEqualTo("MA1");
            assertThat(card.getRoomNumber()).isNull();
            assertThat(card.getLotBookingNumber()).isEqualTo("LB-1");
            assertThatThrownBy(() -> service.get("ST-404")).isInstanceOf(NoSuchElementException.class);
        }
    }
}
