package com.globallogix.delivery.unit;

import com.globallogix.delivery.client.PickupPaymentClient;
import com.globallogix.delivery.dto.response.DeliveryResponse;
import com.globallogix.delivery.entity.Delivery;
import com.globallogix.delivery.entity.DeliveryStatus;
import com.globallogix.delivery.exceptions.custom_exceptions.DeliveryAccessDeniedException;
import com.globallogix.delivery.exceptions.custom_exceptions.DeliveryNotAvailableException;
import com.globallogix.delivery.exceptions.custom_exceptions.DeliveryNotFoundException;
import com.globallogix.delivery.repository.DeliveryRepository;
import com.globallogix.delivery.security.HandoverTokens;
import com.globallogix.delivery.service.DeliveryAssignmentService;
import com.globallogix.delivery.service.EventPublisher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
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

    @Mock
    private PickupPaymentClient pickupPaymentClient;

    @Spy
    private HandoverTokens handoverTokens = new HandoverTokens();

    @InjectMocks
    private DeliveryAssignmentService deliveryAssignmentService;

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

        verify(eventPublisher).enqueueDeliveryAssigned(updatedDelivery);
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
        verify(eventPublisher).enqueueDeliveryCancelled(delivery);
    }

    @Test
    void senderCanCancelAfterPaymentLinkWasRequestedBeforePickup() {
        Long deliveryId = 1L;
        Long senderId = 123L;
        Delivery delivery = createTestDelivery(deliveryId, DeliveryStatus.PICKUP_PENDING, senderId, 555L);
        when(deliveryRepository.findByIdForUpdate(deliveryId)).thenReturn(Optional.of(delivery));

        deliveryAssignmentService.deleteDelivery(deliveryId, senderId);

        verify(deliveryRepository).deleteById(deliveryId);
        verify(eventPublisher).enqueueDeliveryCancelled(delivery);
    }

    @Test
    void deleteDelivery_NotAuthorized() {
        Long deliveryId = 1L;
        Long userId = 123L;
        Long differentUserId = 456L;

        Delivery delivery = createTestDelivery(deliveryId, DeliveryStatus.SEARCHING, differentUserId, null);

        when(deliveryRepository.findByIdForUpdate(deliveryId)).thenReturn(Optional.of(delivery));

        DeliveryAccessDeniedException exception = assertThrows(DeliveryAccessDeniedException.class,
                () -> deliveryAssignmentService.deleteDelivery(deliveryId, userId));

        assertEquals("Not authorized", exception.getMessage());
        verify(deliveryRepository).findByIdForUpdate(deliveryId);
        verify(deliveryRepository, never()).deleteById(any());
        verifyNoInteractions(eventPublisher);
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
        verify(eventPublisher).enqueueHandoverConfirmed(delivery);
    }

    @Test
    void confirmDeliveryBySender_NotAuthorized() {
        Long deliveryId = 1L;
        Long senderId = 123L;
        Long differentSenderId = 456L;

        Delivery delivery = createTestDelivery(deliveryId, DeliveryStatus.COURIER_FOUND, differentSenderId, 555L);

        when(deliveryRepository.findByIdForUpdate(deliveryId)).thenReturn(Optional.of(delivery));

        DeliveryAccessDeniedException exception = assertThrows(DeliveryAccessDeniedException.class,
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
        String token = storeHandoverToken(delivery, Instant.now().plusSeconds(60));

        when(deliveryRepository.findByIdForUpdate(deliveryId)).thenReturn(Optional.of(delivery));
        when(pickupPaymentClient.captureForPickup(deliveryId, courierId)).thenReturn(PickupPaymentClient.Result.CAPTURED);
        when(deliveryRepository.save(delivery)).thenReturn(delivery);

        DeliveryResponse result = deliveryAssignmentService.confirmDeliveryByCourier(deliveryId, courierId, token);

        assertNotNull(result);
        assertEquals(DeliveryStatus.IN_PROGRESS, result.status());
        assertNull(delivery.getHandoverTokenHash());
        assertNull(delivery.getHandoverTokenExpiresAt());
        verify(deliveryRepository).findByIdForUpdate(deliveryId);
        verify(deliveryRepository).save(any(Delivery.class));
        verify(eventPublisher).enqueueDeliveryPickedUp(delivery);
    }

    @Test
    void courierCannotStartDeliveryWhileWaitingForPayment() {
        var delivery = createTestDelivery(1L, DeliveryStatus.PICKUP_PENDING, 123L, 555L);
        String token = storeHandoverToken(delivery, Instant.now().plusSeconds(60));
        when(deliveryRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(delivery));
        when(pickupPaymentClient.captureForPickup(1L, 555L)).thenReturn(PickupPaymentClient.Result.NEW_LINK_REQUESTED);

        assertThrows(DeliveryNotAvailableException.class,
                () -> deliveryAssignmentService.confirmDeliveryByCourier(1L, 555L, token));

        assertEquals(DeliveryStatus.PICKUP_PENDING, delivery.getStatus());
        assertNull(delivery.getCourierAcceptedAt());
        assertEquals(handoverTokens.hash(token), delivery.getHandoverTokenHash());
        verify(pickupPaymentClient).captureForPickup(1L, 555L);
        verify(deliveryRepository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void retryAfterPickupWasCommittedReturnsTheSameStatusWithoutChargingAgain() {
        var delivery = createTestDelivery(1L, DeliveryStatus.IN_PROGRESS, 123L, 555L);
        when(deliveryRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(delivery));

        var result = deliveryAssignmentService.confirmDeliveryByCourier(1L, 555L, "used-qr");

        assertEquals(DeliveryStatus.IN_PROGRESS, result.status());
        verifyNoInteractions(pickupPaymentClient);
        verify(deliveryRepository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void confirmDeliveryByCourier_NotAuthorized() {
        Long deliveryId = 1L;
        Long courierId = 555L;
        Long differentCourierId = 666L;

        Delivery delivery = createTestDelivery(deliveryId, DeliveryStatus.PICKUP_PENDING, 123L, differentCourierId);

        when(deliveryRepository.findByIdForUpdate(deliveryId)).thenReturn(Optional.of(delivery));

        DeliveryAccessDeniedException exception = assertThrows(DeliveryAccessDeniedException.class,
                () -> deliveryAssignmentService.confirmDeliveryByCourier(deliveryId, courierId, handoverTokens.generate()));

        assertEquals("Not authorized", exception.getMessage());
        verify(deliveryRepository).findByIdForUpdate(deliveryId);
        verify(deliveryRepository, never()).save(any());
    }

    @Test
    void expiredQrCannotStartDelivery() {
        var delivery = createTestDelivery(1L, DeliveryStatus.PICKUP_PENDING, 123L, 555L);
        String token = storeHandoverToken(delivery, Instant.now().minusSeconds(1));
        when(deliveryRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(delivery));

        assertThrows(DeliveryNotAvailableException.class,
                () -> deliveryAssignmentService.confirmDeliveryByCourier(1L, 555L, token));

        assertEquals(DeliveryStatus.PICKUP_PENDING, delivery.getStatus());
        verifyNoInteractions(pickupPaymentClient);
        verify(deliveryRepository, never()).save(any());
    }

    private String storeHandoverToken(Delivery delivery, Instant expiresAt) {
        String token = handoverTokens.generate();
        delivery.setHandoverTokenHash(handoverTokens.hash(token));
        delivery.setHandoverTokenExpiresAt(expiresAt);
        return token;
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

        DeliveryAccessDeniedException exception = assertThrows(DeliveryAccessDeniedException.class,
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
        verify(eventPublisher).enqueueDeliveryCompleted(delivery);
    }

    @Test
    void confirmArriveDelivery_NotAuthorized() {
        Long deliveryId = 1L;
        Long senderId = 123L;
        Long differentSenderId = 456L;

        Delivery delivery = createTestDelivery(deliveryId, DeliveryStatus.ARRIVED, differentSenderId, 555L);

        when(deliveryRepository.findByIdForUpdate(deliveryId)).thenReturn(Optional.of(delivery));

        DeliveryAccessDeniedException exception = assertThrows(DeliveryAccessDeniedException.class,
                () -> deliveryAssignmentService.confirmArriveDelivery(deliveryId, senderId));

        assertEquals("Not authorized", exception.getMessage());
        verify(deliveryRepository).findByIdForUpdate(deliveryId);
        verify(deliveryRepository, never()).save(any());
    }
}
