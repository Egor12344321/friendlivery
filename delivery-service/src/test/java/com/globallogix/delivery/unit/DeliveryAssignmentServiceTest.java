package com.globallogix.delivery.unit;

import com.globallogix.delivery.dto.response.DeliveryResponse;
import com.globallogix.delivery.entity.Delivery;
import com.globallogix.delivery.entity.DeliveryStatus;
import com.globallogix.delivery.exceptions.custom_exceptions.DeliveryNotAvailableException;
import com.globallogix.delivery.exceptions.custom_exceptions.DeliveryNotFoundException;
import com.globallogix.delivery.repository.DeliveryRepository;
import com.globallogix.delivery.service.DeliveryAssignmentService;
import com.globallogix.delivery.service.EventPublisher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DeliveryAssignmentServiceTest {

    @Mock
    private DeliveryRepository deliveryRepository;

    @Mock
    private EventPublisher eventPublisher;

    @InjectMocks
    private DeliveryAssignmentService deliveryAssignmentService;

    @BeforeEach
    void startSynchronization() {
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void stopSynchronization() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    private void runAfterCommitCallbacks() {
        verifyNoInteractions(eventPublisher);
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
    }

    private Delivery createTestDelivery(Long id, DeliveryStatus status, Long senderId, Long courierId) {
        return Delivery.builder()
                .id(id)
                .senderId(senderId)
                .courierId(courierId)
                .status(status)
                .fromAirport("SVO")
                .toAirport("JFK")
                .build();
    }

    @Test
    void assignToDelivery_Success() {
        Long deliveryId = 1L;
        Long courierId = 555L;

        Delivery updatedDelivery = createTestDelivery(deliveryId, DeliveryStatus.COURIER_FOUND, 123L, courierId);

        when(deliveryRepository.assignIfSearching(eq(deliveryId), eq(courierId), eq(DeliveryStatus.SEARCHING),
                eq(DeliveryStatus.COURIER_FOUND), any(LocalDateTime.class))).thenReturn(1);
        when(deliveryRepository.findById(deliveryId)).thenReturn(Optional.of(updatedDelivery));

        DeliveryResponse result = deliveryAssignmentService.assignToDelivery(courierId, deliveryId);

        assertNotNull(result);
        assertEquals(courierId, result.courierId());
        assertEquals(DeliveryStatus.COURIER_FOUND, result.status());

        runAfterCommitCallbacks();
        verify(eventPublisher).sendDeliveryAssigned(updatedDelivery);
    }

    @Test
    void assignToDelivery_NotFound() {
        Long deliveryId = 1L;
        Long courierId = 555L;

        when(deliveryRepository.findById(deliveryId)).thenReturn(Optional.empty());

        assertThrows(DeliveryNotFoundException.class, () ->
                deliveryAssignmentService.assignToDelivery(courierId, deliveryId));

        verifyNoInteractions(eventPublisher);
    }

    @Test
    void assignToDelivery_NotAvailable() {
        Long deliveryId = 1L;
        Long courierId = 555L;

        Delivery delivery = createTestDelivery(deliveryId, DeliveryStatus.IN_PROGRESS, 123L, 666L);

        when(deliveryRepository.findById(deliveryId)).thenReturn(Optional.of(delivery));

        assertThrows(DeliveryNotAvailableException.class, () ->
                deliveryAssignmentService.assignToDelivery(courierId, deliveryId));

        verifyNoInteractions(eventPublisher);
    }

    @Test
    void deleteDelivery_Success() {
        Long deliveryId = 1L;
        Long userId = 123L;

        Delivery delivery = createTestDelivery(deliveryId, DeliveryStatus.SEARCHING, userId, null);

        when(deliveryRepository.findByIdForUpdate(deliveryId)).thenReturn(Optional.of(delivery));
        doNothing().when(deliveryRepository).deleteById(deliveryId);

        deliveryAssignmentService.deleteDelivery(deliveryId, userId);

        verify(deliveryRepository).findByIdForUpdate(deliveryId);
        verify(deliveryRepository).deleteById(deliveryId);
        runAfterCommitCallbacks();
        verify(eventPublisher).sendDeliveryCancelled(delivery);
    }

    @Test
    void deleteDelivery_NotAuthorized() {
        Long deliveryId = 1L;
        Long userId = 123L;
        Long differentUserId = 456L;

        Delivery delivery = createTestDelivery(deliveryId, DeliveryStatus.SEARCHING, differentUserId, null);

        when(deliveryRepository.findByIdForUpdate(deliveryId)).thenReturn(Optional.of(delivery));

        RuntimeException exception = assertThrows(RuntimeException.class,
                () -> deliveryAssignmentService.deleteDelivery(deliveryId, userId));

        assertEquals("Not authorized", exception.getMessage());
        verify(deliveryRepository).findByIdForUpdate(deliveryId);
        verify(deliveryRepository, never()).deleteById(any());
    }

    @Test
    void deleteDelivery_NotAvailableStatus() {
        Long deliveryId = 1L;
        Long userId = 123L;

        Delivery delivery = createTestDelivery(deliveryId, DeliveryStatus.IN_PROGRESS, userId, 555L);

        when(deliveryRepository.findByIdForUpdate(deliveryId)).thenReturn(Optional.of(delivery));

        assertThrows(DeliveryNotAvailableException.class,
                () -> deliveryAssignmentService.deleteDelivery(deliveryId, userId));

        verify(deliveryRepository).findByIdForUpdate(deliveryId);
        verify(deliveryRepository, never()).deleteById(any());
    }

    @Test
    void confirmDeliveryBySender_Success() {
        Long deliveryId = 1L;
        Long senderId = 123L;

        Delivery delivery = createTestDelivery(deliveryId, DeliveryStatus.COURIER_FOUND, senderId, 555L);
        Delivery updatedDelivery = createTestDelivery(deliveryId, DeliveryStatus.PICKUP_PENDING, senderId, 555L);

        when(deliveryRepository.findByIdForUpdate(deliveryId)).thenReturn(Optional.of(delivery));
        when(deliveryRepository.save(any(Delivery.class))).thenReturn(updatedDelivery);

        DeliveryResponse result = deliveryAssignmentService.confirmDeliveryBySender(deliveryId, senderId);

        assertNotNull(result);
        assertEquals(DeliveryStatus.PICKUP_PENDING, result.status());
        verify(deliveryRepository).findByIdForUpdate(deliveryId);
        verify(deliveryRepository).save(any(Delivery.class));
        runAfterCommitCallbacks();
        verify(eventPublisher).sendHandoverConfirmed(delivery);
    }

    @Test
    void confirmDeliveryBySender_NotAuthorized() {
        Long deliveryId = 1L;
        Long senderId = 123L;
        Long differentSenderId = 456L;

        Delivery delivery = createTestDelivery(deliveryId, DeliveryStatus.COURIER_FOUND, differentSenderId, 555L);

        when(deliveryRepository.findByIdForUpdate(deliveryId)).thenReturn(Optional.of(delivery));

        RuntimeException exception = assertThrows(RuntimeException.class,
                () -> deliveryAssignmentService.confirmDeliveryBySender(deliveryId, senderId));

        assertEquals("Not authorized", exception.getMessage());
        verify(deliveryRepository).findByIdForUpdate(deliveryId);
        verify(deliveryRepository, never()).save(any());
    }

    @Test
    void confirmDeliveryByCourier_Success() {
        Long deliveryId = 1L;
        Long courierId = 555L;

        Delivery delivery = createTestDelivery(deliveryId, DeliveryStatus.PICKUP_PENDING, 123L, courierId);
        Delivery updatedDelivery = createTestDelivery(deliveryId, DeliveryStatus.IN_PROGRESS, 123L, courierId);

        when(deliveryRepository.findByIdForUpdate(deliveryId)).thenReturn(Optional.of(delivery));
        when(deliveryRepository.save(any(Delivery.class))).thenReturn(updatedDelivery);

        DeliveryResponse result = deliveryAssignmentService.confirmDeliveryByCourier(deliveryId, courierId);

        assertNotNull(result);
        assertEquals(DeliveryStatus.IN_PROGRESS, result.status());
        verify(deliveryRepository).findByIdForUpdate(deliveryId);
        verify(deliveryRepository).save(any(Delivery.class));
    }

    @Test
    void confirmDeliveryByCourier_NotAuthorized() {
        Long deliveryId = 1L;
        Long courierId = 555L;
        Long differentCourierId = 666L;

        Delivery delivery = createTestDelivery(deliveryId, DeliveryStatus.PICKUP_PENDING, 123L, differentCourierId);

        when(deliveryRepository.findByIdForUpdate(deliveryId)).thenReturn(Optional.of(delivery));

        RuntimeException exception = assertThrows(RuntimeException.class,
                () -> deliveryAssignmentService.confirmDeliveryByCourier(deliveryId, courierId));

        assertEquals("Not authorized", exception.getMessage());
        verify(deliveryRepository).findByIdForUpdate(deliveryId);
        verify(deliveryRepository, never()).save(any());
    }

    @Test
    void confirmDelivery_Success() {
        Long deliveryId = 1L;
        Long courierId = 555L;

        Delivery delivery = createTestDelivery(deliveryId, DeliveryStatus.IN_PROGRESS, 123L, courierId);
        Delivery updatedDelivery = createTestDelivery(deliveryId, DeliveryStatus.ARRIVED, 123L, courierId);

        when(deliveryRepository.findByIdForUpdate(deliveryId)).thenReturn(Optional.of(delivery));
        when(deliveryRepository.save(any(Delivery.class))).thenReturn(updatedDelivery);

        DeliveryResponse result = deliveryAssignmentService.confirmDelivery(deliveryId, courierId);

        assertNotNull(result);
        assertEquals(DeliveryStatus.ARRIVED, result.status());
        verify(deliveryRepository).findByIdForUpdate(deliveryId);
        verify(deliveryRepository).save(any(Delivery.class));
    }

    @Test
    void confirmDelivery_NotAuthorized() {
        Long deliveryId = 1L;
        Long courierId = 555L;
        Long differentCourierId = 666L;

        Delivery delivery = createTestDelivery(deliveryId, DeliveryStatus.IN_PROGRESS, 123L, differentCourierId);

        when(deliveryRepository.findByIdForUpdate(deliveryId)).thenReturn(Optional.of(delivery));

        RuntimeException exception = assertThrows(RuntimeException.class,
                () -> deliveryAssignmentService.confirmDelivery(deliveryId, courierId));

        assertEquals("Not authorized", exception.getMessage());
        verify(deliveryRepository).findByIdForUpdate(deliveryId);
        verify(deliveryRepository, never()).save(any());
    }

    @Test
    void confirmArriveDelivery_Success() {
        Long deliveryId = 1L;
        Long senderId = 123L;

        Delivery delivery = createTestDelivery(deliveryId, DeliveryStatus.ARRIVED, senderId, 555L);
        Delivery updatedDelivery = createTestDelivery(deliveryId, DeliveryStatus.DELIVERED, senderId, 555L);

        when(deliveryRepository.findByIdForUpdate(deliveryId)).thenReturn(Optional.of(delivery));
        when(deliveryRepository.save(any(Delivery.class))).thenReturn(updatedDelivery);

        DeliveryResponse result = deliveryAssignmentService.confirmArriveDelivery(deliveryId, senderId);

        assertNotNull(result);
        assertEquals(DeliveryStatus.DELIVERED, result.status());
        verify(deliveryRepository).findByIdForUpdate(deliveryId);
        verify(deliveryRepository).save(any(Delivery.class));
        runAfterCommitCallbacks();
        verify(eventPublisher).sendDeliveryCompleted(delivery);
    }

    @Test
    void confirmArriveDelivery_NotAuthorized() {
        Long deliveryId = 1L;
        Long senderId = 123L;
        Long differentSenderId = 456L;

        Delivery delivery = createTestDelivery(deliveryId, DeliveryStatus.ARRIVED, differentSenderId, 555L);

        when(deliveryRepository.findByIdForUpdate(deliveryId)).thenReturn(Optional.of(delivery));

        RuntimeException exception = assertThrows(RuntimeException.class,
                () -> deliveryAssignmentService.confirmArriveDelivery(deliveryId, senderId));

        assertEquals("Not authorized", exception.getMessage());
        verify(deliveryRepository).findByIdForUpdate(deliveryId);
        verify(deliveryRepository, never()).save(any());
    }
}
