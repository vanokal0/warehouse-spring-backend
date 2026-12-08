package com.vanokal0.warehouse_backend.services;

import com.vanokal0.warehouse_backend.dto.ProductShipmentDTO;
import com.vanokal0.warehouse_backend.mappers.ProductShipmentMapper;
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
class ProductShipmentServiceTest {

    @Mock
    private LotBookingRepository lotBookingRepository;
    @Mock
    private EmployeeRepository employeeRepository;
    @Mock
    private RoomRepository roomRepository;
    @Mock
    private ProductShipmentRepository productShipmentRepository;
    @Mock
    private OrderProductRepository orderProductRepository;
    @Mock
    private StoredProductRepository storedProductRepository;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private ConcreteProductRepository concreteProductRepository;
    @Mock
    private ProductShipmentMapper productShipmentMapper;
    @Mock
    private OrderStatusRepository orderStatusRepository;
    @Mock
    private ActionLogService actionLogService;

    @InjectMocks
    private ProductShipmentService service;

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
        order = order(10, "ACM-100", "STORED");
        concreteProduct = concreteProduct(20, "Apples");
        room = room(30, "MA100-1", warehouse, true);
        orderProduct = orderProduct(40, order, concreteProduct, 10);

        // supplier differs from the order's supplier so the existing supplier check passes
        booking = new LotBooking();
        booking.setBookingNumber("BK-1");
        booking.setSupplier(supplier("Carrier Ltd"));
        booking.setParkingLot(parkingLot(50, "D1-1T", dock(60, "D1", warehouse, true), "Truck", true));

        when(lotBookingRepository.findByBookingNumber("BK-1")).thenReturn(Optional.of(booking));
        when(employeeRepository.findByFirstNameAndLastName("Ivan", "Petrenko")).thenReturn(Optional.of(employee));
        when(orderRepository.findByOrderNumber("ACM-100")).thenReturn(Optional.of(order));
        when(concreteProductRepository.findByProductName("Apples")).thenReturn(Optional.of(concreteProduct));
        when(roomRepository.findByRoomNumber("MA100-1")).thenReturn(Optional.of(room));
        when(orderProductRepository.findByConcreteProductAndOrder(concreteProduct, order)).thenReturn(Optional.of(orderProduct));
        when(productShipmentRepository.findByOrderProduct(orderProduct)).thenReturn(List.of());
        when(storedProductRepository.save(any(StoredProduct.class))).thenAnswer(inv -> inv.getArgument(0));
        when(productShipmentRepository.save(any(ProductShipment.class))).thenAnswer(inv -> inv.getArgument(0));
        when(orderProductRepository.findOrderProductsByOrderId(10)).thenReturn(List.of(orderProduct));
    }

    private static ProductShipmentDTO dto(int quantity) {
        ProductShipmentDTO dto = new ProductShipmentDTO();
        dto.setOrderNumber("ACM-100");
        dto.setProduct("Apples");
        dto.setQuantity(quantity);
        dto.setRoomNumber("MA100-1");
        dto.setLotBookingNumber("BK-1");
        dto.setEmployee("Ivan Petrenko");
        return dto;
    }

    private static ProductShipment shipmentWithQuantity(int quantity) {
        ProductShipment s = new ProductShipment();
        s.setProductQuantity(quantity);
        return s;
    }

    @Nested
    class CreateShipment {

        @Test
        void validInput_savesShipmentAndReturnsDto() {
            ProductShipmentDTO result = service.createShipment(dto(4));

            assertThat(result.getNumber()).startsWith("SH-");
            assertThat(result.getLotNumber()).isEqualTo("D1-1T");
            verify(productShipmentRepository).save(any(ProductShipment.class));
        }

        @Test
        void unknownEmployee_throws() {
            when(employeeRepository.findByFirstNameAndLastName("Ivan", "Petrenko")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.createShipment(dto(4)))
                    .isInstanceOf(NoSuchElementException.class)
                    .hasMessage("Оператора не знайдено.");
        }

        @Test
        void quantityAboveOrderQuantity_isCheckedBeforeTotal() {
            when(productShipmentRepository.findByOrderProduct(orderProduct))
                    .thenReturn(List.of(shipmentWithQuantity(5)));

            assertThatThrownBy(() -> service.createShipment(dto(11)))
                    .isInstanceOf(NoSuchElementException.class)
                    .hasMessage("Кількість продуктів відправлення більше за вказану у замовлені.");
            verify(productShipmentRepository, never()).save(any());
        }

        @Test
        void totalAboveOrderQuantity_throws() {
            when(productShipmentRepository.findByOrderProduct(orderProduct))
                    .thenReturn(List.of(shipmentWithQuantity(4), shipmentWithQuantity(3)));

            assertThatThrownBy(() -> service.createShipment(dto(4)))
                    .isInstanceOf(NoSuchElementException.class)
                    .hasMessage("Сумарна кількість продуктів відправлень більше за вказану у замовлені.");
        }

        @Test
        void roomTypeMismatch_throws() {
            room.setProductType(productType("Electronics"));

            assertThatThrownBy(() -> service.createShipment(dto(4)))
                    .isInstanceOf(NoSuchElementException.class)
                    .hasMessage("Обрана кімната не містить цієї продукції");
            verify(productShipmentRepository, never()).save(any());
        }
    }

    @Nested
    class CreateShipmentFrom {

        private StoredProduct source;
        private OrderProduct otherLine;

        @BeforeEach
        void setUpSource() {
            source = new StoredProduct();
            source.setId(70);
            source.setRoom(room);
            source.setConcreteProduct(concreteProduct);
            source.setProductQuantity(10);
            source.setStoragePlace(storagePlace(80, "A-01", room, true));
            otherLine = orderProduct(41, order, concreteProduct(21, "Pears"), 2);
            when(productShipmentRepository.findByStoredProduct(source)).thenReturn(List.of());
            when(orderProductRepository.findOrderProductsByOrderId(10)).thenReturn(List.of(orderProduct, otherLine));
            when(orderStatusRepository.findByStatusName("SHIPPED")).thenReturn(Optional.of(orderStatus("SHIPPED")));
        }

        @Test
        void referencesSourceStock_withoutCreatingStockRow_andAuditsAsEmployee() {
            ProductShipment shipment = service.createShipmentFrom(orderProduct, source, booking, employee, 4);

            assertThat(shipment.getShipmentNumber()).startsWith("SH-");
            assertThat(shipment.getStoredProduct()).isSameAs(source);
            assertThat(shipment.getProductQuantity()).isEqualTo(4);
            assertThat(shipment.getEmployee()).isSameAs(employee);
            assertThat(shipment.getLotBooking()).isSameAs(booking);
            assertThat(shipment.getShipmentDateTime()).isNotNull();
            verify(productShipmentRepository).save(shipment);
            verify(storedProductRepository, never()).save(any());
            verify(actionLogService).logAction(eq(7), eq("CREATE"), eq("ProductShipment"), any(), isNull(),
                    argThat(state -> "A-01".equals(state.get("storagePlace"))));
        }

        @Test
        void marksOrderShipped_onlyWhenEveryLineIsFullyShipped() {
            // first answer: validation before saving; second: totals after saving
            when(productShipmentRepository.findByOrderProduct(orderProduct))
                    .thenReturn(List.of(), List.of(shipmentWithQuantity(10)));
            when(productShipmentRepository.findByOrderProduct(otherLine)).thenReturn(List.of(shipmentWithQuantity(1)));
            service.createShipmentFrom(orderProduct, source, booking, employee, 10);
            verify(orderRepository, never()).save(any());

            when(productShipmentRepository.findByOrderProduct(otherLine))
                    .thenReturn(List.of(shipmentWithQuantity(1)), List.of(shipmentWithQuantity(2)));
            service.createShipmentFrom(otherLine, source, booking, employee, 1);
            verify(orderRepository).save(order);
            assertThat(order.getOrderStatus().getStatusName()).isEqualTo("SHIPPED");
        }

        @Test
        void rejectsMoreThanSourceStockOnHand() {
            when(productShipmentRepository.findByStoredProduct(source)).thenReturn(List.of(shipmentWithQuantity(8)));

            assertThatThrownBy(() -> service.createShipmentFrom(orderProduct, source, booking, employee, 3))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("only 2 unit(s) left");
            verify(productShipmentRepository, never()).save(any());
        }

        @Test
        void keepsOrderQuantityValidation() {
            when(productShipmentRepository.findByOrderProduct(orderProduct)).thenReturn(List.of(shipmentWithQuantity(8)));

            assertThatThrownBy(() -> service.createShipmentFrom(orderProduct, source, booking, employee, 3))
                    .isInstanceOf(NoSuchElementException.class);
            verify(productShipmentRepository, never()).save(any());
        }
    }

    @Nested
    class UpdateShipment {

        private ProductShipment existing;

        @BeforeEach
        void setUpExisting() {
            StoredProduct storedProduct = new StoredProduct();
            storedProduct.setRoom(room);
            existing = new ProductShipment();
            existing.setShipmentNumber("SH-1");
            existing.setEmployee(employee);
            existing.setStoredProduct(storedProduct);
            existing.setOrderProduct(orderProduct);
            existing.setLotBooking(booking);
            existing.setProductQuantity(5);
            when(productShipmentRepository.findByShipmentNumber("SH-1")).thenReturn(Optional.of(existing));
        }

        @Test
        void unknownEmployee_throwsMessageWithoutTrailingPeriod() {
            when(employeeRepository.findByFirstNameAndLastName("Ivan", "Petrenko")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.updateShipment("SH-1", dto(4)))
                    .isInstanceOf(NoSuchElementException.class)
                    .hasMessage("Оператора не знайдено");
        }

        @Test
        void totalExcludesCurrentShipmentQuantity() {
            when(productShipmentRepository.findByOrderProduct(orderProduct))
                    .thenReturn(List.of(existing, shipmentWithQuantity(3)));

            assertThatCode(() -> service.updateShipment("SH-1", dto(7))).doesNotThrowAnyException();
            assertThat(existing.getProductQuantity()).isEqualTo(7);
        }

        @Test
        void quantityAboveOrderQuantity_isReportedAsTotalFirst() {
            when(productShipmentRepository.findByOrderProduct(orderProduct))
                    .thenReturn(List.of(existing));

            assertThatThrownBy(() -> service.updateShipment("SH-1", dto(11)))
                    .isInstanceOf(NoSuchElementException.class)
                    .hasMessage("Сумарна кількість продуктів відправлень більше за вказану у замовлені.");
        }

        @Test
        void roomTypeMismatch_throws() {
            room.setProductType(productType("Electronics"));

            assertThatThrownBy(() -> service.updateShipment("SH-1", dto(4)))
                    .isInstanceOf(NoSuchElementException.class)
                    .hasMessage("Обрана кімната не містить цієї продукції");
            verify(productShipmentRepository, never()).save(any());
        }
    }
}
