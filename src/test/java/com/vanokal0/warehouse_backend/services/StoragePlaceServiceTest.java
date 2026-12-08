package com.vanokal0.warehouse_backend.services;

import com.vanokal0.warehouse_backend.dto.StoragePlaceDTO;
import com.vanokal0.warehouse_backend.mappers.StoragePlaceMapper;
import com.vanokal0.warehouse_backend.model.FloorplanShelf;
import com.vanokal0.warehouse_backend.model.FloorplanShelfSlot;
import com.vanokal0.warehouse_backend.model.NavNode;
import com.vanokal0.warehouse_backend.model.Room;
import com.vanokal0.warehouse_backend.model.StoragePlace;
import com.vanokal0.warehouse_backend.model.Warehouse;
import com.vanokal0.warehouse_backend.repositories.FloorplanShelfSlotRepository;
import com.vanokal0.warehouse_backend.repositories.NavNodeRepository;
import com.vanokal0.warehouse_backend.repositories.RoomRepository;
import com.vanokal0.warehouse_backend.repositories.StoragePlaceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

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
class StoragePlaceServiceTest {

    @Mock
    private StoragePlaceRepository storagePlaceRepository;
    @Mock
    private RoomRepository roomRepository;
    @Mock
    private NavNodeRepository navNodeRepository;
    @Mock
    private FloorplanShelfSlotRepository floorplanShelfSlotRepository;
    @Mock
    private ActionLogService actionLogService;

    private StoragePlaceService service;
    private Room room;

    @BeforeEach
    void setUp() {
        service = new StoragePlaceService(storagePlaceRepository, roomRepository, navNodeRepository,
                floorplanShelfSlotRepository, new StoragePlaceMapper(), actionLogService);
        Warehouse warehouse = warehouse(1, "MA1", "Addr", true);
        room = room(3, "MA1-1", warehouse, true);
    }

    private static NavNode node(String code, StoragePlace place) {
        NavNode node = new NavNode();
        node.setCode(code);
        node.setStoragePlace(place);
        return node;
    }

    @Test
    void create_normalizesCode_savesActivePlace_andLogs() {
        when(roomRepository.findByRoomNumber("MA1-1")).thenReturn(Optional.of(room));
        when(storagePlaceRepository.existsByCode("A-01")).thenReturn(false);
        when(storagePlaceRepository.save(any())).thenAnswer(inv -> {
            StoragePlace p = inv.getArgument(0);
            p.setId(7);
            return p;
        });

        StoragePlaceDTO result = service.create("MA1-1", new StoragePlaceDTO(" a-01 ", null, null, null));

        assertThat(result).isEqualTo(new StoragePlaceDTO("A-01", "MA1-1", "MA1", null));
        ArgumentCaptor<StoragePlace> captor = ArgumentCaptor.forClass(StoragePlace.class);
        verify(storagePlaceRepository).save(captor.capture());
        assertThat(captor.getValue().getRoom()).isSameAs(room);
        assertThat(captor.getValue().getIsActive()).isTrue();
        verify(actionLogService).logAction(110, "CREATE", "StoragePlace", 7, null,
                Map.of("code", "A-01", "room", "MA1-1"));
    }

    @Test
    void create_rejectsInvalidCode() {
        when(roomRepository.findByRoomNumber("MA1-1")).thenReturn(Optional.of(room));

        assertThatThrownBy(() -> service.create("MA1-1", new StoragePlaceDTO("A 01", null, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
        verify(storagePlaceRepository, never()).save(any());
    }

    @Test
    void create_rejectsDuplicateCode() {
        when(roomRepository.findByRoomNumber("MA1-1")).thenReturn(Optional.of(room));
        when(storagePlaceRepository.existsByCode("A-01")).thenReturn(true);

        assertThatThrownBy(() -> service.create("MA1-1", new StoragePlaceDTO("A-01", null, null, null)))
                .isInstanceOf(IllegalStateException.class);
        verify(storagePlaceRepository, never()).save(any());
    }

    @Test
    void create_rejectsInactiveRoom() {
        room.setIsActive(false);
        when(roomRepository.findByRoomNumber("MA1-1")).thenReturn(Optional.of(room));

        assertThatThrownBy(() -> service.create("MA1-1", new StoragePlaceDTO("A-01", null, null, null)))
                .isInstanceOf(NoSuchElementException.class);
    }

    @Test
    void getByCode_returnsLinkedNodeCode() {
        StoragePlace place = storagePlace(7, "A-01", room, true);
        when(storagePlaceRepository.findByCode("A-01")).thenReturn(Optional.of(place));
        when(navNodeRepository.findByStoragePlace(place)).thenReturn(Optional.of(node("T1", place)));

        assertThat(service.getByCode("a-01")).isEqualTo(new StoragePlaceDTO("A-01", "MA1-1", "MA1", "T1"));
    }

    @Test
    void getByCode_throws_whenArchived() {
        when(storagePlaceRepository.findByCode("A-01")).thenReturn(Optional.of(storagePlace(7, "A-01", room, false)));

        assertThatThrownBy(() -> service.getByCode("A-01")).isInstanceOf(NoSuchElementException.class);
    }

    @Test
    void getByRoom_mapsNodeCodes() {
        StoragePlace linked = storagePlace(7, "A-01", room, true);
        StoragePlace unlinked = storagePlace(8, "A-02", room, true);
        when(roomRepository.findByRoomNumber("MA1-1")).thenReturn(Optional.of(room));
        when(storagePlaceRepository.findByRoomAndIsActiveTrueOrderByCodeAsc(room)).thenReturn(List.of(linked, unlinked));
        when(navNodeRepository.findByStoragePlaceIn(List.of(linked, unlinked))).thenReturn(List.of(node("T1", linked)));

        assertThat(service.getByRoom("MA1-1")).extracting(StoragePlaceDTO::getNodeCode).containsExactly("T1", null);
    }

    @Test
    void archive_rejectsPlaceLinkedToNode() {
        StoragePlace place = storagePlace(7, "A-01", room, true);
        when(storagePlaceRepository.findByCode("A-01")).thenReturn(Optional.of(place));
        when(navNodeRepository.findByStoragePlace(place)).thenReturn(Optional.of(node("T1", place)));

        assertThatThrownBy(() -> service.archive("A-01")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("T1");
        assertThat(place.getIsActive()).isTrue();
        verifyNoInteractions(actionLogService);
    }

    @Test
    void archive_rejectsPlacePositionedOnFloorplanShelf() {
        StoragePlace place = storagePlace(7, "A-01", room, true);
        FloorplanShelf shelf = new FloorplanShelf();
        shelf.setCode("SH-1");
        FloorplanShelfSlot slot = new FloorplanShelfSlot();
        slot.setShelf(shelf);
        slot.setStoragePlace(place);
        when(storagePlaceRepository.findByCode("A-01")).thenReturn(Optional.of(place));
        when(navNodeRepository.findByStoragePlace(place)).thenReturn(Optional.empty());
        when(floorplanShelfSlotRepository.findByStoragePlace(place)).thenReturn(Optional.of(slot));

        assertThatThrownBy(() -> service.archive("A-01")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SH-1");
        assertThat(place.getIsActive()).isTrue();
        verify(storagePlaceRepository, never()).save(any());
        verifyNoInteractions(actionLogService);
    }

    @Test
    void archive_deactivatesAndLogs() {
        StoragePlace place = storagePlace(7, "A-01", room, true);
        when(storagePlaceRepository.findByCode("A-01")).thenReturn(Optional.of(place));
        when(navNodeRepository.findByStoragePlace(place)).thenReturn(Optional.empty());

        service.archive("A-01");

        assertThat(place.getIsActive()).isFalse();
        verify(storagePlaceRepository).save(place);
        verify(actionLogService).logAction(eq(110), eq("DELETE"), eq("StoragePlace"), eq(7), anyMap(), isNull());
    }
}
