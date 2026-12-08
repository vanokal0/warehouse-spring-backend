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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * SpotPointer task lifecycle (PENDING -> IN_PROGRESS -> COMPLETED). Creating/starting a task changes no stock;
 * completing a task creates the ProductPlacement ({@link ProductPlacementService}) or the ProductShipment from the
 * task's source stock ({@link ProductShipmentService}).
 */
@Service
public class SpotTaskService {
    private static final Integer MANAGER_ID = 110;
    private static final List<SpotTaskStatus> OPEN_STATUSES = List.of(SpotTaskStatus.PENDING, SpotTaskStatus.IN_PROGRESS);
    private static final Sort LIST_ORDER = Sort.by("createdAt", "id");
    private static final int DEFAULT_GUEST_TTL_MINUTES = 30;
    private static final int MAX_GUEST_TTL_MINUTES = 240;
    private static final int MAX_GUEST_NAME_LENGTH = 100;
    private static final int GUEST_TOKEN_BYTES = 32;

    private final SpotTaskRepository spotTaskRepository;
    private final WarehouseRepository warehouseRepository;
    private final OrderRepository orderRepository;
    private final ConcreteProductRepository concreteProductRepository;
    private final OrderProductRepository orderProductRepository;
    private final StoragePlaceRepository storagePlaceRepository;
    private final LotBookingRepository lotBookingRepository;
    private final EmployeeRepository employeeRepository;
    private final ProductPlacementRepository productPlacementRepository;
    private final ProductShipmentRepository productShipmentRepository;
    private final NavNodeRepository navNodeRepository;
    private final ProductPlacementService productPlacementService;
    private final ProductShipmentService productShipmentService;
    private final SpotTaskMapper spotTaskMapper;
    private final ActionLogService actionLogService;
    private final SecureRandom random = new SecureRandom();

    @Autowired
    public SpotTaskService(SpotTaskRepository spotTaskRepository, WarehouseRepository warehouseRepository,
                           OrderRepository orderRepository, ConcreteProductRepository concreteProductRepository,
                           OrderProductRepository orderProductRepository,
                           StoragePlaceRepository storagePlaceRepository, LotBookingRepository lotBookingRepository,
                           EmployeeRepository employeeRepository, ProductPlacementRepository productPlacementRepository,
                           ProductShipmentRepository productShipmentRepository, NavNodeRepository navNodeRepository,
                           ProductPlacementService productPlacementService,
                           ProductShipmentService productShipmentService,
                           SpotTaskMapper spotTaskMapper, ActionLogService actionLogService) {
        this.spotTaskRepository = spotTaskRepository;
        this.warehouseRepository = warehouseRepository;
        this.orderRepository = orderRepository;
        this.concreteProductRepository = concreteProductRepository;
        this.orderProductRepository = orderProductRepository;
        this.storagePlaceRepository = storagePlaceRepository;
        this.lotBookingRepository = lotBookingRepository;
        this.employeeRepository = employeeRepository;
        this.productPlacementRepository = productPlacementRepository;
        this.productShipmentRepository = productShipmentRepository;
        this.navNodeRepository = navNodeRepository;
        this.productPlacementService = productPlacementService;
        this.productShipmentService = productShipmentService;
        this.spotTaskMapper = spotTaskMapper;
        this.actionLogService = actionLogService;
    }

    @Transactional
    public SpotTaskDTO create(SpotTaskCreateDTO dto) {
        if (dto == null) {
            throw new IllegalArgumentException("Task data is required.");
        }
        SpotTaskType type = parseEnum(SpotTaskType.class, dto.getType(), "type", true);
        String orderNumber = requireText(dto.getOrderNumber(), "orderNumber");
        String productName = requireText(dto.getProduct(), "product");
        Integer quantity = dto.getQuantity();
        if (quantity == null || quantity <= 0) {
            throw new IllegalArgumentException("Quantity must be a positive integer.");
        }

        Order order = orderRepository.findByOrderNumber(orderNumber)
                .orElseThrow(() -> new NoSuchElementException("Order " + orderNumber + " not found."));
        ConcreteProduct product = concreteProductRepository.findByProductName(productName)
                .orElseThrow(() -> new NoSuchElementException("Product " + productName + " not found."));
        OrderProduct orderProduct = orderProductRepository.findByConcreteProductAndOrder(product, order)
                .flatMap(op -> orderProductRepository.findWithLockById(op.getId()))
                .orElseThrow(() -> new NoSuchElementException(
                        "Product " + productName + " is not part of order " + orderNumber + "."));

        SpotTask task = new SpotTask();
        task.setTaskType(type);
        task.setOrderProduct(orderProduct);
        task.setQuantity(quantity);

        String roomNumber = trimToNull(dto.getRoomNumber());
        String warehouseNumber = trimToNull(dto.getWarehouseNumber());
        Warehouse warehouse;
        if (type == SpotTaskType.PLACEMENT) {
            if (trimToNull(dto.getSourcePlacementNumber()) != null) {
                throw new IllegalArgumentException("sourcePlacementNumber is only allowed for SHIPMENT tasks.");
            }
            if (roomNumber != null || trimToNull(dto.getStoragePlaceCode()) != null) {
                throw new IllegalArgumentException("roomNumber and storagePlaceCode are not accepted for PLACEMENT tasks;"
                        + " the operator selects the storage place on completion.");
            }
            if (warehouseNumber == null) {
                throw new IllegalArgumentException("warehouseNumber is required for PLACEMENT tasks.");
            }
            if (trimToNull(dto.getLotBookingNumber()) == null) {
                throw new IllegalArgumentException("lotBookingNumber is required for PLACEMENT tasks.");
            }
            warehouse = warehouseRepository.findByNumber(warehouseNumber)
                    .orElseThrow(() -> new NoSuchElementException("Warehouse " + warehouseNumber + " not found."));
            validatePlacementQuantity(orderProduct, quantity);
        } else {
            if (trimToNull(dto.getLotBookingNumber()) == null) {
                throw new IllegalArgumentException("lotBookingNumber is required for SHIPMENT tasks.");
            }
            StoredProduct source = resolveShipmentSource(orderProduct, trimToNull(dto.getSourcePlacementNumber()), quantity);
            if (roomNumber != null && !roomNumber.equals(source.getRoom().getRoomNumber())) {
                throw new IllegalArgumentException("Room " + roomNumber + " does not hold the selected source stock (room "
                        + source.getRoom().getRoomNumber() + ").");
            }
            warehouse = source.getRoom().getWarehouse();
            if (warehouseNumber != null && !warehouseNumber.equals(warehouse.getNumber())) {
                throw new IllegalArgumentException("The selected source stock is in warehouse " + warehouse.getNumber()
                        + ", not " + warehouseNumber + ".");
            }
            String placeCode = trimToNull(StoragePlaceService.normalizeCode(dto.getStoragePlaceCode()));
            if (placeCode != null && !placeCode.equals(source.getStoragePlace().getCode())) {
                throw new IllegalArgumentException("The selected source stock is at storage place "
                        + source.getStoragePlace().getCode() + ", not " + placeCode + ".");
            }
            task.setSourceStoredProduct(source);
            task.setRoom(source.getRoom());
            task.setStoragePlace(source.getStoragePlace());
        }

        if (!Boolean.TRUE.equals(warehouse.getIsActive())) {
            throw new IllegalArgumentException("Warehouse " + warehouse.getNumber() + " is not active.");
        }
        task.setWarehouse(warehouse);

        String bookingNumber = trimToNull(dto.getLotBookingNumber());
        if (bookingNumber != null) {
            LotBooking booking = lotBookingRepository.findByBookingNumber(bookingNumber)
                    .orElseThrow(() -> new NoSuchElementException("Lot booking " + bookingNumber + " not found."));
            validateBookingWarehouse(booking, warehouse);
            task.setLotBooking(booking);
        }
        if (dto.getAssignedEmployeeId() != null) {
            task.setAssignedEmployee(findEmployeeForWarehouse(dto.getAssignedEmployeeId(), warehouse));
        }

        task.setTaskNumber(generateTaskNumber());
        task.setStatus(SpotTaskStatus.PENDING);
        task.setCreatedAt(Instant.now());
        task = spotTaskRepository.save(task);

        actionLogService.logAction(MANAGER_ID, "CREATE", "SpotTask", task.getId(), null, auditState(task));
        return toDTO(task);
    }

    @Transactional(readOnly = true)
    public List<SpotTaskDTO> list(String warehouseNumber, String status, String type, Integer employeeId) {
        SpotTaskStatus statusFilter = parseEnum(SpotTaskStatus.class, status, "status", false);
        SpotTaskType typeFilter = parseEnum(SpotTaskType.class, type, "type", false);
        String warehouse = trimToNull(warehouseNumber);

        Specification<SpotTask> spec = (root, query, cb) -> cb.conjunction();
        if (warehouse != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("warehouse").get("number"), warehouse));
        }
        if (statusFilter != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("status"), statusFilter));
        }
        if (typeFilter != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("taskType"), typeFilter));
        }
        if (employeeId != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("assignedEmployee").get("id"), employeeId));
        }
        return toDTOs(spotTaskRepository.findAll(spec, LIST_ORDER));
    }

    @Transactional(readOnly = true)
    public SpotTaskDTO get(String taskNumber) {
        return toDTO(findTask(taskNumber, false));
    }

    /**
     * Claims and starts a PENDING task. Repeating the call by the same employee on their IN_PROGRESS task is a
     * no-op, so mobile clients can safely retry.
     */
    @Transactional
    public SpotTaskDTO start(String taskNumber, SpotTaskStartDTO dto) {
        if (dto == null || dto.getEmployeeId() == null) {
            throw new IllegalArgumentException("employeeId is required.");
        }
        SpotTask task = findTask(taskNumber, true);
        Employee employee = findEmployeeForWarehouse(dto.getEmployeeId(), task.getWarehouse());
        requireNotDelegated(task);
        Employee assignee = task.getAssignedEmployee();
        boolean assignedToCaller = assignee != null && assignee.getId().equals(employee.getId());

        if (task.getStatus() == SpotTaskStatus.IN_PROGRESS) {
            if (assignedToCaller) {
                return toDTO(task);
            }
            throw new IllegalStateException("Task " + task.getTaskNumber() + " is already in progress by another employee.");
        }
        if (task.getStatus() != SpotTaskStatus.PENDING) {
            throw new IllegalStateException("Task " + task.getTaskNumber() + " cannot be started from status "
                    + task.getStatus() + ".");
        }
        if (assignee != null && !assignedToCaller) {
            throw new IllegalStateException("Task " + task.getTaskNumber() + " is assigned to another employee.");
        }
        if (spotTaskRepository.existsByAssignedEmployeeAndStatus(employee, SpotTaskStatus.IN_PROGRESS)) {
            throw new IllegalStateException("Employee " + employee.getId() + " already has a task in progress.");
        }
        if (task.getTaskType() == SpotTaskType.SHIPMENT) {
            requireMappedSourcePlace(task);
        }

        Map<String, Object> prevState = auditState(task);
        task.setStatus(SpotTaskStatus.IN_PROGRESS);
        task.setAssignedEmployee(employee);
        task.setStartedAt(Instant.now());
        // Flush so constraint/version conflicts surface here (mapped to 409) instead of at commit.
        task = spotTaskRepository.saveAndFlush(task);

        actionLogService.logAction(employee.getId(), "UPDATE", "SpotTask", task.getId(), prevState, auditState(task));
        return toDTO(task);
    }

    /**
     * Completes an IN_PROGRESS task at the selected/scanned storage place in one transaction:
     * PLACEMENT creates the ProductPlacement and its stock at the place ({@link ProductPlacementService});
     * SHIPMENT requires the scanned place to be the task's source place and creates the ProductShipment from the
     * source stock ({@link ProductShipmentService}). Repeating the call with the same employee and place is a no-op.
     */
    @Transactional
    public SpotTaskDTO complete(String taskNumber, SpotTaskCompleteDTO dto) {
        if (dto == null || dto.getEmployeeId() == null) {
            throw new IllegalArgumentException("employeeId is required.");
        }
        String placeCode = trimToNull(StoragePlaceService.normalizeCode(dto.getStoragePlaceCode()));
        if (placeCode == null) {
            throw new IllegalArgumentException("storagePlaceCode is required.");
        }
        SpotTask task = findTask(taskNumber, true);
        Employee employee = findEmployeeForWarehouse(dto.getEmployeeId(), task.getWarehouse());
        Employee assignee = task.getAssignedEmployee();
        boolean assignedToCaller = assignee != null && assignee.getId().equals(employee.getId());

        if (task.getStatus() == SpotTaskStatus.COMPLETED) {
            if (assignedToCaller && task.getStoragePlace() != null && placeCode.equals(task.getStoragePlace().getCode())) {
                return toDTO(task);
            }
            throw new IllegalStateException("Task " + task.getTaskNumber() + " is already completed.");
        }
        requireNotDelegated(task);
        if (task.getStatus() != SpotTaskStatus.IN_PROGRESS) {
            throw new IllegalStateException("Task " + task.getTaskNumber() + " must be started before completion.");
        }
        if (!assignedToCaller) {
            throw new IllegalStateException("Task " + task.getTaskNumber() + " is in progress by another employee.");
        }
        if (task.getLotBooking() == null) {
            throw new IllegalStateException("Task " + task.getTaskNumber() + " has no lot booking; it cannot be completed.");
        }

        Map<String, Object> prevState = auditState(task);
        SpotTask completed = executeCompletion(task, placeCode, employee);
        actionLogService.logAction(employee.getId(), "UPDATE", "SpotTask", completed.getId(), prevState, auditState(completed));
        return toDTO(completed);
    }

    // Shared by employee and guest completion; responsible = employee recorded on the placement/shipment.
    private SpotTask executeCompletion(SpotTask task, String placeCode, Employee responsible) {
        if (task.getTaskType() == SpotTaskType.PLACEMENT) {
            completePlacement(task, placeCode, responsible);
        } else {
            completeShipment(task, placeCode, responsible);
        }
        task.setStatus(SpotTaskStatus.COMPLETED);
        task.setCompletedAt(Instant.now());
        if (task.getGuestName() != null) {
            task.setGuestTokenRevokedAt(task.getCompletedAt());
        }
        return spotTaskRepository.saveAndFlush(task);
    }

    /**
     * Delegates a task to an external guest and returns a new short-lived, task-scoped access token (shown once; only
     * its SHA-256 hash is stored). Allowed for unassigned PENDING tasks, and for re-issuing access to the same guest
     * while they execute the task. Re-issuing replaces (invalidates) the previous token.
     */
    @Transactional
    public SpotTaskGuestAccessDTO delegateToGuest(String taskNumber, SpotTaskGuestDelegateDTO dto) {
        if (dto == null || dto.getEmployeeId() == null) {
            throw new IllegalArgumentException("employeeId is required.");
        }
        String guestName = requireText(dto.getGuestName(), "guestName");
        if (guestName.length() > MAX_GUEST_NAME_LENGTH) {
            throw new IllegalArgumentException("guestName must be at most " + MAX_GUEST_NAME_LENGTH + " characters.");
        }
        int ttlMinutes = dto.getTtlMinutes() == null ? DEFAULT_GUEST_TTL_MINUTES : dto.getTtlMinutes();
        if (ttlMinutes < 1 || ttlMinutes > MAX_GUEST_TTL_MINUTES) {
            throw new IllegalArgumentException("ttlMinutes must be between 1 and " + MAX_GUEST_TTL_MINUTES + ".");
        }
        SpotTask task = findTask(taskNumber, true);
        Employee delegator = findEmployeeForWarehouse(dto.getEmployeeId(), task.getWarehouse());

        if (task.getStatus() == SpotTaskStatus.COMPLETED) {
            throw new IllegalStateException("Task " + task.getTaskNumber() + " is already completed.");
        }
        if (task.getAssignedEmployee() != null) {
            throw new IllegalStateException("Task " + task.getTaskNumber() + " is assigned to employee "
                    + task.getAssignedEmployee().getId() + "; it cannot be delegated to a guest.");
        }
        if (task.getStatus() == SpotTaskStatus.IN_PROGRESS && !guestName.equals(task.getGuestName())) {
            throw new IllegalStateException("Task " + task.getTaskNumber() + " is in progress by guest "
                    + task.getGuestName() + "; access can only be re-issued to the same guest.");
        }
        if (task.getLotBooking() == null) {
            throw new IllegalStateException("Task " + task.getTaskNumber() + " has no lot booking; it cannot be completed.");
        }
        if (task.getTaskType() == SpotTaskType.SHIPMENT) {
            requireMappedSourcePlace(task);
        }

        Map<String, Object> prevState = auditState(task);
        String token = generateGuestToken();
        Instant now = Instant.now();
        task.setGuestName(guestName);
        task.setGuestDelegatedBy(delegator);
        task.setGuestDelegatedAt(now);
        task.setGuestTokenHash(hashGuestToken(token));
        task.setGuestTokenExpiresAt(now.plus(Duration.ofMinutes(ttlMinutes)));
        task.setGuestTokenRevokedAt(null);
        task = spotTaskRepository.saveAndFlush(task);

        actionLogService.logAction(delegator.getId(), "UPDATE", "SpotTask", task.getId(), prevState, auditState(task));
        return new SpotTaskGuestAccessDTO(task.getTaskNumber(), guestName, delegator.getId(), token,
                task.getGuestTokenExpiresAt(), "/guest/spot-tasks/" + task.getTaskNumber() + "#token=" + token);
    }

    // Withdraws a guest delegation of a PENDING task (the task returns to the employee pool; the token stops working).
    @Transactional
    public SpotTaskDTO revokeGuestAccess(String taskNumber, Integer employeeId) {
        if (employeeId == null) {
            throw new IllegalArgumentException("employeeId is required.");
        }
        SpotTask task = findTask(taskNumber, true);
        Employee employee = findEmployeeForWarehouse(employeeId, task.getWarehouse());
        if (task.getGuestName() == null) {
            throw new IllegalStateException("Task " + task.getTaskNumber() + " is not delegated to a guest.");
        }
        if (task.getStatus() != SpotTaskStatus.PENDING) {
            throw new IllegalStateException("Task " + task.getTaskNumber() + " is " + task.getStatus()
                    + " by guest " + task.getGuestName() + "; only a PENDING delegation can be withdrawn.");
        }

        Map<String, Object> prevState = auditState(task);
        task.setGuestName(null);
        task.setGuestDelegatedBy(null);
        task.setGuestDelegatedAt(null);
        task.setGuestTokenHash(null);
        task.setGuestTokenExpiresAt(null);
        task.setGuestTokenRevokedAt(null);
        task = spotTaskRepository.saveAndFlush(task);

        actionLogService.logAction(employee.getId(), "UPDATE", "SpotTask", task.getId(), prevState, auditState(task));
        return toDTO(task);
    }

    @Transactional(readOnly = true)
    public SpotTaskDTO guestGet(String taskNumber, String token) {
        return toDTO(resolveGuestTask(taskNumber, token, false));
    }

    // Starts the delegated task as the guest; repeating on the guest's IN_PROGRESS task is a no-op.
    @Transactional
    public SpotTaskDTO guestStart(String taskNumber, String token) {
        SpotTask task = resolveGuestTask(taskNumber, token, true);
        if (task.getStatus() == SpotTaskStatus.IN_PROGRESS) {
            return toDTO(task);
        }
        if (task.getStatus() != SpotTaskStatus.PENDING) {
            throw new IllegalStateException("Task " + task.getTaskNumber() + " cannot be started from status "
                    + task.getStatus() + ".");
        }
        Employee responsible = requireActiveDelegator(task);
        if (task.getTaskType() == SpotTaskType.SHIPMENT) {
            requireMappedSourcePlace(task);
        }

        Map<String, Object> prevState = auditState(task);
        task.setStatus(SpotTaskStatus.IN_PROGRESS);
        task.setStartedAt(Instant.now());
        task = spotTaskRepository.saveAndFlush(task);

        actionLogService.logAction(responsible.getId(), "UPDATE", "SpotTask", task.getId(), prevState, guestAuditState(task));
        return toDTO(task);
    }

    /**
     * Completes the delegated IN_PROGRESS task as the guest with the same validations/business logic as employee
     * completion. The created placement/shipment and the audit entry are attributed to the delegating employee; the
     * task keeps the guest as executor. Completion invalidates the token, so a repeated call gets 410.
     */
    @Transactional
    public SpotTaskDTO guestComplete(String taskNumber, String token, SpotTaskGuestCompleteDTO dto) {
        String placeCode = trimToNull(StoragePlaceService.normalizeCode(dto == null ? null : dto.getStoragePlaceCode()));
        if (placeCode == null) {
            throw new IllegalArgumentException("storagePlaceCode is required.");
        }
        SpotTask task = resolveGuestTask(taskNumber, token, true);
        if (task.getStatus() != SpotTaskStatus.IN_PROGRESS) {
            throw new IllegalStateException("Task " + task.getTaskNumber() + " must be started before completion.");
        }
        if (task.getLotBooking() == null) {
            throw new IllegalStateException("Task " + task.getTaskNumber() + " has no lot booking; it cannot be completed.");
        }
        Employee responsible = requireActiveDelegator(task);

        Map<String, Object> prevState = auditState(task);
        SpotTask completed = executeCompletion(task, placeCode, responsible);
        actionLogService.logAction(responsible.getId(), "UPDATE", "SpotTask", completed.getId(), prevState,
                guestAuditState(completed));
        return toDTO(completed);
    }

    private SpotTask resolveGuestTask(String taskNumber, String token, boolean lock) {
        String number = requireText(taskNumber, "taskNumber");
        String rawToken = trimToNull(token);
        if (rawToken == null) {
            throw new GuestAccessDeniedException("Guest access token is required.");
        }
        String hash = hashGuestToken(rawToken);
        Optional<SpotTask> found = lock
                ? spotTaskRepository.findWithLockByGuestTokenHash(hash)
                : spotTaskRepository.findByGuestTokenHash(hash);
        // Same response for unknown tokens and tokens of other tasks: a token grants access to its own task only.
        SpotTask task = found.filter(t -> t.getTaskNumber().equals(number))
                .orElseThrow(() -> new GuestAccessDeniedException("Invalid guest access token for task " + number + "."));
        if (task.getGuestTokenRevokedAt() != null) {
            throw new GuestAccessExpiredException("Guest access to task " + number + " has ended; the task is "
                    + task.getStatus() + ".", number, task.getStatus());
        }
        if (!Instant.now().isBefore(task.getGuestTokenExpiresAt())) {
            throw new GuestAccessExpiredException("Guest access to task " + number + " has expired; ask for a new QR code.",
                    number, task.getStatus());
        }
        return task;
    }

    private Employee requireActiveDelegator(SpotTask task) {
        Employee delegator = task.getGuestDelegatedBy();
        if (delegator == null || !Boolean.TRUE.equals(delegator.getIsActive()) || delegator.getWarehouse() == null
                || !delegator.getWarehouse().getId().equals(task.getWarehouse().getId())) {
            throw new IllegalStateException("The employee who delegated task " + task.getTaskNumber()
                    + " is no longer active in its warehouse; ask for a new QR code.");
        }
        return delegator;
    }

    private static void requireNotDelegated(SpotTask task) {
        if (task.getGuestName() != null) {
            throw new IllegalStateException("Task " + task.getTaskNumber() + " is delegated to guest "
                    + task.getGuestName() + "; it is executed via guest access.");
        }
    }

    private String generateGuestToken() {
        byte[] bytes = new byte[GUEST_TOKEN_BYTES];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hashGuestToken(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available.", e);
        }
    }

    private void completePlacement(SpotTask task, String placeCode, Employee employee) {
        StoragePlace place = resolveCompletionPlace(placeCode, task);

        // Serializes with task creation/completion on the same order line; re-checks against placements made since.
        OrderProduct orderProduct = lockOrderProduct(task);
        int placed = placedQuantity(orderProduct);
        int remaining = orderProduct.getProductQuantity() - placed;
        if (task.getQuantity() > remaining) {
            throw new IllegalStateException("Quantity " + task.getQuantity() + " exceeds the remaining quantity to place ("
                    + Math.max(remaining, 0) + ": ordered " + orderProduct.getProductQuantity() + ", placed " + placed + ").");
        }

        ProductPlacement placement = productPlacementService.createPlacementAt(orderProduct, place, task.getLotBooking(),
                employee, task.getQuantity());
        task.setRoom(place.getRoom());
        task.setStoragePlace(place);
        task.setProductPlacement(placement);
    }

    private void completeShipment(SpotTask task, String placeCode, Employee employee) {
        StoragePlace place = task.getStoragePlace();
        if (place != null && !placeCode.equals(place.getCode())) {
            throw new IllegalArgumentException("Scanned storage place " + placeCode + " does not match the task source place "
                    + place.getCode() + ".");
        }
        requireMappedSourcePlace(task);
        StoredProduct source = task.getSourceStoredProduct();

        // Serializes with task creation/completion on the same order line; re-checks against shipments made since.
        OrderProduct orderProduct = lockOrderProduct(task);
        int shipped = productShipmentRepository.findByOrderProduct(orderProduct).stream()
                .mapToInt(ProductShipment::getProductQuantity).sum();
        int remaining = orderProduct.getProductQuantity() - shipped;
        if (task.getQuantity() > remaining) {
            throw new IllegalStateException("Quantity " + task.getQuantity() + " exceeds the remaining quantity to ship ("
                    + Math.max(remaining, 0) + ": ordered " + orderProduct.getProductQuantity() + ", shipped " + shipped + ").");
        }
        int onHand = source.getProductQuantity() - productShipmentRepository.findByStoredProduct(source).stream()
                .mapToInt(ProductShipment::getProductQuantity).sum();
        if (task.getQuantity() > onHand) {
            throw new IllegalStateException("Source stock at " + place.getCode() + " has only " + Math.max(onHand, 0)
                    + " unit(s) left.");
        }

        ProductShipment shipment = productShipmentService.createShipmentFrom(orderProduct, source, task.getLotBooking(),
                employee, task.getQuantity());
        task.setProductShipment(shipment);
    }

    private OrderProduct lockOrderProduct(SpotTask task) {
        return orderProductRepository.findWithLockById(task.getOrderProduct().getId())
                .orElseThrow(() -> new NoSuchElementException("Order product of task " + task.getTaskNumber() + " not found."));
    }

    // SHIPMENT tasks must point at source stock whose storage place is linked to a TARGET node of the warehouse map.
    private void requireMappedSourcePlace(SpotTask task) {
        StoredProduct source = task.getSourceStoredProduct();
        StoragePlace place = task.getStoragePlace();
        if (source == null || place == null || source.getStoragePlace() == null
                || !source.getStoragePlace().getId().equals(place.getId()) || !isAtMappedPlace(source)) {
            throw new IllegalStateException("Task " + task.getTaskNumber() + " has no source stock at a storage place"
                    + " linked to a TARGET node of the warehouse map; recreate the task.");
        }
    }

    private boolean isAtMappedPlace(StoredProduct stock) {
        StoragePlace place = stock.getStoragePlace();
        if (place == null || !Boolean.TRUE.equals(place.getIsActive())
                || !place.getRoom().getId().equals(stock.getRoom().getId())) {
            return false;
        }
        Integer warehouseId = stock.getRoom().getWarehouse().getId();
        return navNodeRepository.findByStoragePlace(place)
                .filter(node -> node.getNodeType() == NavNodeType.TARGET
                        && node.getWarehouseMap().getWarehouse().getId().equals(warehouseId))
                .isPresent();
    }

    private StoragePlace resolveCompletionPlace(String code, SpotTask task) {
        Warehouse warehouse = task.getWarehouse();
        StoragePlace place = storagePlaceRepository.findByCode(code)
                .filter(StoragePlace::getIsActive)
                .orElseThrow(() -> new NoSuchElementException("Storage place " + code + " not found."));
        Room room = place.getRoom();
        if (!room.getWarehouse().getId().equals(warehouse.getId())) {
            throw new IllegalArgumentException("Storage place " + code + " is not in warehouse " + warehouse.getNumber() + ".");
        }
        if (!Boolean.TRUE.equals(room.getIsActive())) {
            throw new IllegalArgumentException("Room " + room.getRoomNumber() + " is not active.");
        }
        if (task.getRoom() != null && !task.getRoom().getId().equals(room.getId())) {
            throw new IllegalArgumentException("Storage place " + code + " is not in room " + task.getRoom().getRoomNumber() + ".");
        }
        validateRoomMatchesProduct(room, task.getOrderProduct().getConcreteProduct());
        NavNode node = navNodeRepository.findByStoragePlace(place).orElse(null);
        if (node == null || node.getNodeType() != NavNodeType.TARGET
                || !node.getWarehouseMap().getWarehouse().getId().equals(warehouse.getId())) {
            throw new IllegalArgumentException("Storage place " + code + " is not linked to a TARGET node of the warehouse "
                    + warehouse.getNumber() + " map.");
        }
        return place;
    }

    private static void validateBookingWarehouse(LotBooking booking, Warehouse warehouse) {
        ParkingLot lot = booking.getParkingLot();
        Warehouse bookingWarehouse = lot == null || lot.getLoadingDock() == null ? null : lot.getLoadingDock().getWarehouse();
        if (bookingWarehouse != null && !bookingWarehouse.getId().equals(warehouse.getId())) {
            throw new IllegalArgumentException("Lot booking " + booking.getBookingNumber() + " belongs to warehouse "
                    + bookingWarehouse.getNumber() + ", not " + warehouse.getNumber() + ".");
        }
    }

    private int placedQuantity(OrderProduct orderProduct) {
        return productPlacementRepository.findByOrderProduct(orderProduct).stream()
                .mapToInt(ProductPlacement::getProductQuantity).sum();
    }

    private SpotTask findTask(String taskNumber, boolean lock) {
        String number = requireText(taskNumber, "taskNumber");
        Optional<SpotTask> task = lock
                ? spotTaskRepository.findWithLockByTaskNumber(number)
                : spotTaskRepository.findByTaskNumber(number);
        return task.orElseThrow(() -> new NoSuchElementException("Task " + number + " not found."));
    }

    private void validatePlacementQuantity(OrderProduct orderProduct, int quantity) {
        int placed = placedQuantity(orderProduct);
        int reserved = spotTaskRepository.sumQuantityByOrderProduct(orderProduct, SpotTaskType.PLACEMENT, OPEN_STATUSES);
        int remaining = orderProduct.getProductQuantity() - placed - reserved;
        if (quantity > remaining) {
            throw new IllegalStateException("Quantity " + quantity + " exceeds the remaining quantity to place ("
                    + Math.max(remaining, 0) + ": ordered " + orderProduct.getProductQuantity() + ", placed " + placed
                    + ", in open tasks " + reserved + ").");
        }
    }

    // Stock of an order product is the stored_product created by its placement(s); shipments reference it.
    private StoredProduct resolveShipmentSource(OrderProduct orderProduct, String sourcePlacementNumber, int quantity) {
        List<ProductShipment> shipments = productShipmentRepository.findByOrderProduct(orderProduct);
        int shipped = shipments.stream().mapToInt(ProductShipment::getProductQuantity).sum();
        int reserved = spotTaskRepository.sumQuantityByOrderProduct(orderProduct, SpotTaskType.SHIPMENT, OPEN_STATUSES);
        int remaining = orderProduct.getProductQuantity() - shipped - reserved;
        if (quantity > remaining) {
            throw new IllegalStateException("Quantity " + quantity + " exceeds the remaining quantity to ship ("
                    + Math.max(remaining, 0) + ": ordered " + orderProduct.getProductQuantity() + ", shipped " + shipped
                    + ", in open tasks " + reserved + ").");
        }

        if (sourcePlacementNumber != null) {
            ProductPlacement placement = productPlacementRepository.findByPlacementNumber(sourcePlacementNumber)
                    .orElseThrow(() -> new NoSuchElementException("Placement " + sourcePlacementNumber + " not found."));
            if (placement.getOrderProduct() == null || !placement.getOrderProduct().getId().equals(orderProduct.getId())) {
                throw new IllegalArgumentException("Placement " + sourcePlacementNumber
                        + " does not belong to this order product.");
            }
            StoredProduct stock = placement.getStoredProduct();
            if (!isAtMappedPlace(stock)) {
                throw new IllegalStateException("Stock of placement " + sourcePlacementNumber + " is not at a storage place"
                        + " linked to a TARGET node of the warehouse map.");
            }
            int available = availableStock(stock, shipments);
            if (quantity > available) {
                throw new IllegalStateException("Placement " + sourcePlacementNumber + " has only " + available
                        + " unit(s) available to ship.");
            }
            return stock;
        }

        List<ProductPlacement> placements = productPlacementRepository.findByOrderProduct(orderProduct).stream()
                .sorted(Comparator.comparing(ProductPlacement::getId))
                .toList();
        if (placements.isEmpty()) {
            throw new IllegalStateException("Product " + orderProduct.getConcreteProduct().getProductName()
                    + " of order " + orderProduct.getOrder().getOrderNumber() + " has not been placed yet.");
        }
        // Never pick stock without a known pick location: only batches at mapped storage places are candidates.
        List<StoredProduct> mapped = placements.stream()
                .map(ProductPlacement::getStoredProduct)
                .filter(this::isAtMappedPlace)
                .toList();
        if (mapped.isEmpty()) {
            throw new IllegalStateException("No stock of " + orderProduct.getConcreteProduct().getProductName()
                    + " (order " + orderProduct.getOrder().getOrderNumber() + ") is at a storage place linked to a TARGET"
                    + " node of the warehouse map.");
        }
        return mapped.stream()
                .filter(stock -> availableStock(stock, shipments) >= quantity)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No single mapped stock batch has " + quantity
                        + " unit(s) available; specify sourcePlacementNumber or lower the quantity."));
    }

    // Legacy stock rows are never decremented, so availability = stored - shipped from it - open shipment tasks.
    private int availableStock(StoredProduct stock, List<ProductShipment> shipmentsOfOrderProduct) {
        int shippedFromStock = shipmentsOfOrderProduct.stream()
                .filter(s -> s.getStoredProduct().getId().equals(stock.getId()))
                .mapToInt(ProductShipment::getProductQuantity).sum();
        int reserved = spotTaskRepository.sumQuantityBySourceStoredProduct(stock, OPEN_STATUSES);
        return stock.getProductQuantity() - shippedFromStock - reserved;
    }

    private Employee findEmployeeForWarehouse(Integer employeeId, Warehouse warehouse) {
        Employee employee = employeeRepository.findById(employeeId)
                .filter(Employee::getIsActive)
                .orElseThrow(() -> new NoSuchElementException("Employee " + employeeId + " not found."));
        if (employee.getWarehouse() == null || !employee.getWarehouse().getId().equals(warehouse.getId())) {
            throw new IllegalArgumentException("Employee " + employeeId + " does not work in warehouse "
                    + warehouse.getNumber() + ".");
        }
        return employee;
    }

    private static void validateRoomMatchesProduct(Room room, ConcreteProduct product) {
        Product base = product.getProduct();
        if (base == null || base.getProductType() == null
                || !Objects.equals(base.getProductType().getTypeName(), room.getProductType().getTypeName())) {
            throw new IllegalArgumentException("Room " + room.getRoomNumber() + " does not store products of this type.");
        }
    }

    private SpotTaskDTO toDTO(SpotTask task) {
        return toDTOs(List.of(task)).getFirst();
    }

    private List<SpotTaskDTO> toDTOs(List<SpotTask> tasks) {
        List<StoragePlace> places = tasks.stream().map(SpotTask::getStoragePlace).filter(Objects::nonNull).toList();
        Map<Integer, String> nodeCodeByPlaceId = places.isEmpty() ? Map.of()
                : navNodeRepository.findByStoragePlaceIn(places).stream()
                .collect(Collectors.toMap(n -> n.getStoragePlace().getId(), NavNode::getCode, (a, b) -> a));

        List<StoredProduct> sources = tasks.stream().map(SpotTask::getSourceStoredProduct).filter(Objects::nonNull).toList();
        Map<Integer, String> placementByStockId = sources.isEmpty() ? Map.of()
                : productPlacementRepository.findByStoredProductIn(sources).stream()
                .sorted(Comparator.comparing(ProductPlacement::getId))
                .collect(Collectors.toMap(p -> p.getStoredProduct().getId(), ProductPlacement::getPlacementNumber,
                        (a, b) -> a));

        return tasks.stream()
                .map(task -> spotTaskMapper.toDTO(task,
                        task.getStoragePlace() == null ? null : nodeCodeByPlaceId.get(task.getStoragePlace().getId()),
                        task.getSourceStoredProduct() == null ? null
                                : placementByStockId.get(task.getSourceStoredProduct().getId())))
                .toList();
    }

    private Map<String, Object> auditState(SpotTask task) {
        Map<String, Object> state = new HashMap<>();
        state.put("taskNumber", task.getTaskNumber());
        state.put("type", task.getTaskType().name());
        state.put("status", task.getStatus().name());
        state.put("quantity", task.getQuantity());
        state.put("room", task.getRoom() == null ? null : task.getRoom().getRoomNumber());
        state.put("storagePlace", task.getStoragePlace() == null ? null : task.getStoragePlace().getCode());
        state.put("placementNumber", task.getProductPlacement() == null ? null : task.getProductPlacement().getPlacementNumber());
        state.put("shipmentNumber", task.getProductShipment() == null ? null : task.getProductShipment().getShipmentNumber());
        state.put("assignedEmployeeId", task.getAssignedEmployee() == null ? null : task.getAssignedEmployee().getId());
        state.put("guestName", task.getGuestName());
        state.put("guestDelegatedByEmployeeId", task.getGuestDelegatedBy() == null ? null : task.getGuestDelegatedBy().getId());
        state.put("guestAccessExpiresAt", task.getGuestTokenExpiresAt() == null ? null : task.getGuestTokenExpiresAt().toString());
        return state;
    }

    // Audit entries of guest actions are logged under the delegating employee (ActionLog needs an employee id).
    private Map<String, Object> guestAuditState(SpotTask task) {
        Map<String, Object> state = auditState(task);
        state.put("actor", "GUEST");
        return state;
    }

    private String generateTaskNumber() {
        String number;
        do {
            number = "ST-" + (100000 + random.nextInt(900000));
        } while (spotTaskRepository.existsByTaskNumber(number));
        return number;
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String value, String field, boolean required) {
        String normalized = trimToNull(value);
        if (normalized == null) {
            if (required) {
                throw new IllegalArgumentException(field + " is required.");
            }
            return null;
        }
        try {
            return Enum.valueOf(type, normalized.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(field + " must be one of " + Arrays.toString(type.getEnumConstants()) + ".");
        }
    }

    private static String requireText(String value, String field) {
        String trimmed = trimToNull(value);
        if (trimmed == null) {
            throw new IllegalArgumentException(field + " is required.");
        }
        return trimmed;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
