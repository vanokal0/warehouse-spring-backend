package com.vanokal0.warehouse_backend.services;

import com.vanokal0.warehouse_backend.dto.ProductPlacementDTO;
import com.vanokal0.warehouse_backend.mappers.ProductPlacementMapper;
import com.vanokal0.warehouse_backend.model.*;
import com.vanokal0.warehouse_backend.repositories.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

import static com.vanokal0.warehouse_backend.TestFixtures.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ProductPlacementServiceTest {

    @Mock
    private ActionLogService actionLogService;
    @Mock
    private LotBookingRepository lotBookingRepository;
    @Mock
    private EmployeeRepository employeeRepository;
    @Mock
    private RoomRepository roomRepository;
    @Mock
    private ProductPlacementRepository productPlacementRepository;
    @Mock
    private ProductPlacementMapper productPlacementMapper;
    @Mock
    private OrderProductRepository orderProductRepository;
    @Mock
    private StoredProductRepository storedProductRepository;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private ConcreteProductRepository concreteProductRepository;
    @Mock
    private OrderStatusRepository orderStatusRepository;

    @InjectMocks
    private ProductPlacementService service;

    private Employee employee;
    private Order order;
    private ConcreteProduct concreteProduct;
    private Room room;
    private OrderProduct orderProduct;
    private LotBooking booking;

    @BeforeEach
    void setUp() {
        Warehouse warehouse = warehouse(1, "MA100", "Addr", true);
        employee = employee(7, "Ivan", "Petrenko", "Operator", warehouse, true);
        order = order(10, "ACM-100", "CREATED");
        concreteProduct = concreteProduct(20, "Apples");
        room = room(30, "MA100-1", warehouse, true);
        orderProduct = orderProduct(40, order, concreteProduct, 10);

        booking = new LotBooking();
        booking.setBookingNumber("BK-1");
        booking.setSupplier(supplier("Acme Corp"));
        booking.setParkingLot(parkingLot(50, "D1-1T", dock(60, "D1", warehouse, true), "Truck", true));

        when(lotBookingRepository.findByBookingNumber("BK-1")).thenReturn(Optional.of(booking));
        when(employeeRepository.findByFirstNameAndLastName("Ivan", "Petrenko")).thenReturn(Optional.of(employee));
        when(orderRepository.findByOrderNumber("ACM-100")).thenReturn(Optional.of(order));
        when(concreteProductRepository.findByProductName("Apples")).thenReturn(Optional.of(concreteProduct));
        when(roomRepository.findByRoomNumber("MA100-1")).thenReturn(Optional.of(room));
        when(orderProductRepository.findByConcreteProductAndOrder(concreteProduct, order)).thenReturn(Optional.of(orderProduct));
        when(productPlacementRepository.findByOrderProduct(orderProduct)).thenReturn(List.of());
        when(storedProductRepository.save(any(StoredProduct.class))).thenAnswer(inv -> inv.getArgument(0));
        when(productPlacementRepository.save(any(ProductPlacement.class))).thenAnswer(inv -> inv.getArgument(0));
        when(orderProductRepository.findOrderProductsByOrderId(10)).thenReturn(List.of(orderProduct));
    }

    private static ProductPlacementDTO dto(int quantity) {
        ProductPlacementDTO dto = new ProductPlacementDTO();
        dto.setOrderNumber("ACM-100");
        dto.setProduct("Apples");
        dto.setQuantity(quantity);
        dto.setRoomNumber("MA100-1");
        dto.setLotBookingNumber("BK-1");
        dto.setEmployee("Ivan Petrenko");
        return dto;
    }

    private static ProductPlacement placementWithQuantity(int quantity) {
        ProductPlacement p = new ProductPlacement();
        p.setProductQuantity(quantity);
        return p;
    }

    @Nested
    class CreatePlacement {

        @Test
        void validInput_savesPlacementAndReturnsDto() {
            ProductPlacementDTO result = service.createPlacement(dto(4));

            assertThat(result.getNumber()).startsWith("PL-");
            assertThat(result.getLotNumber()).isEqualTo("D1-1T");
            verify(productPlacementRepository).save(any(ProductPlacement.class));
        }

        @Test
        void unknownEmployee_throws() {
            when(employeeRepository.findByFirstNameAndLastName("Ivan", "Petrenko")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.createPlacement(dto(4)))
                    .isInstanceOf(NoSuchElementException.class)
                    .hasMessage("Оператора не знайдено");
        }

        @Test
        void roomTypeMismatch_isCheckedBeforeQuantity() {
            room.setProductType(productType("Electronics"));

            assertThatThrownBy(() -> service.createPlacement(dto(11)))
                    .isInstanceOf(NoSuchElementException.class)
                    .hasMessage("Обрана кімната не відповідає типу продукції");
        }

        @Test
        void quantityAboveOrderQuantity_throws() {
            assertThatThrownBy(() -> service.createPlacement(dto(11)))
                    .isInstanceOf(NoSuchElementException.class)
                    .hasMessage("Кількість продуктів отримань більше за вказану у замовлені.");
            verify(productPlacementRepository, never()).save(any());
        }

        @Test
        void totalAboveOrderQuantity_throws() {
            when(productPlacementRepository.findByOrderProduct(orderProduct))
                    .thenReturn(List.of(placementWithQuantity(4), placementWithQuantity(3)));

            assertThatThrownBy(() -> service.createPlacement(dto(4)))
                    .isInstanceOf(NoSuchElementException.class)
                    .hasMessage("Сумарна кількість продуктів отримань більше за вказану у замовлені.");
            verify(productPlacementRepository, never()).save(any());
        }

        @Test
        void totalEqualToOrderQuantity_isAllowed() {
            when(productPlacementRepository.findByOrderProduct(orderProduct))
                    .thenReturn(List.of(placementWithQuantity(4), placementWithQuantity(3)));

            assertThatCode(() -> service.createPlacement(dto(3))).doesNotThrowAnyException();
        }
    }

    @Nested
    class CreatePlacementAt {

        @Test
        void createsPlacementWithStockAtStoragePlace_auditedByEmployee_andUpdatesOrderStatus() {
            StoragePlace place = storagePlace(70, "A-01", room, true);
            when(productPlacementRepository.existsByOrderProduct(orderProduct)).thenReturn(true);
            OrderStatus stored = orderStatus("STORED");
            when(orderStatusRepository.findByStatusName("STORED")).thenReturn(Optional.of(stored));

            ProductPlacement placement = service.createPlacementAt(orderProduct, place, booking, employee, 4);

            assertThat(placement.getPlacementNumber()).startsWith("PL-");
            assertThat(placement.getProductQuantity()).isEqualTo(4);
            assertThat(placement.getEmployee()).isSameAs(employee);
            assertThat(placement.getLotBooking()).isSameAs(booking);
            assertThat(placement.getStoredProduct().getRoom()).isSameAs(room);
            assertThat(placement.getStoredProduct().getStoragePlace()).isSameAs(place);
            assertThat(placement.getStoredProduct().getProductQuantity()).isEqualTo(4);
            verify(actionLogService).logAction(eq(7), eq("CREATE"), eq("ProductPlacement"), any(), isNull(),
                    argThat(state -> "A-01".equals(state.get("storagePlace"))));
            assertThat(order.getOrderStatus()).isSameAs(stored);
            verify(orderRepository).save(order);
        }

        @Test
        void appliesLegacyQuantityValidation() {
            when(productPlacementRepository.findByOrderProduct(orderProduct)).thenReturn(List.of(placementWithQuantity(8)));

            assertThatThrownBy(() -> service.createPlacementAt(orderProduct, storagePlace(70, "A-01", room, true),
                    booking, employee, 3)).isInstanceOf(NoSuchElementException.class);
            verify(productPlacementRepository, never()).save(any());
        }
    }

    @Nested
    class UpdatePlacement {

        private ProductPlacement existing;

        @BeforeEach
        void setUpExisting() {
            StoredProduct storedProduct = new StoredProduct();
            storedProduct.setRoom(room);
            existing = new ProductPlacement();
            existing.setPlacementNumber("PL-1");
            existing.setEmployee(employee);
            existing.setStoredProduct(storedProduct);
            existing.setOrderProduct(orderProduct);
            existing.setLotBooking(booking);
            existing.setProductQuantity(5);
            when(productPlacementRepository.findByPlacementNumber("PL-1")).thenReturn(Optional.of(existing));
        }

        @Test
        void totalExcludesCurrentPlacementQuantity() {
            when(productPlacementRepository.findByOrderProduct(orderProduct))
                    .thenReturn(List.of(existing, placementWithQuantity(3)));

            assertThatCode(() -> service.updatePlacement("PL-1", dto(7))).doesNotThrowAnyException();
            assertThat(existing.getProductQuantity()).isEqualTo(7);
        }

        @Test
        void totalAboveOrderQuantity_throws() {
            when(productPlacementRepository.findByOrderProduct(orderProduct))
                    .thenReturn(List.of(existing, placementWithQuantity(3)));

            assertThatThrownBy(() -> service.updatePlacement("PL-1", dto(8)))
                    .isInstanceOf(NoSuchElementException.class)
                    .hasMessage("Сумарна кількість продуктів отримань більше за вказану у замовлені.");
        }

        @Test
        void unknownEmployee_throws() {
            when(employeeRepository.findByFirstNameAndLastName("Ivan", "Petrenko")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.updatePlacement("PL-1", dto(4)))
                    .isInstanceOf(NoSuchElementException.class)
                    .hasMessage("Оператора не знайдено");
        }

        @Test
        void quantityIsCheckedBeforeRoomType() {
            room.setProductType(productType("Electronics"));

            assertThatThrownBy(() -> service.updatePlacement("PL-1", dto(11)))
                    .isInstanceOf(NoSuchElementException.class)
                    .hasMessage("Кількість продуктів отримань більше за вказану у замовлені.");
        }

        @Test
        void roomTypeMismatch_throws() {
            room.setProductType(productType("Electronics"));

            assertThatThrownBy(() -> service.updatePlacement("PL-1", dto(4)))
                    .isInstanceOf(NoSuchElementException.class)
                    .hasMessage("Обрана кімната не відповідає типу продукції");
            verify(productPlacementRepository, never()).save(any());
        }
    }
}
