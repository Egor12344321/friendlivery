package com.globallogix.flight;

import com.globallogix.flight.dto.DeliveryDto;
import com.globallogix.flight.entity.CourierProfile;
import com.globallogix.flight.entity.CourierRoute;
import com.globallogix.flight.exception.custom_exceptions.ProfileNotFoundException;
import com.globallogix.flight.repository.CourierProfileRepository;
import com.globallogix.flight.repository.CourierRouteRepository;
import com.globallogix.flight.service.CourierNotificationPublisher;
import com.globallogix.flight.service.DeliveryAvailability;
import com.globallogix.flight.service.DeliveryMatchRequest;
import com.globallogix.flight.service.MatchingService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MatchingServiceTest {
    private static final long COURIER_ID = 1L;
    private static final LocalDate DEADLINE = LocalDate.now().plusDays(5);

    @Mock
    private DeliveryAvailability deliveryAvailability;

    @Mock
    private CourierProfileRepository courierProfileRepository;

    @Mock
    private CourierRouteRepository courierRouteRepository;

    @Mock
    private CourierNotificationPublisher notificationPublisher;

    @InjectMocks
    private MatchingService matchingService;

    @Test
    void matchesAirportsAndDeadlineOnTheSameRoute() {
        var matching = delivery(10L, DEADLINE.plusDays(2), 3.0);
        var tooEarly = delivery(11L, DEADLINE, 3.0);
        var tooHeavy = delivery(12L, DEADLINE.plusDays(2), 11.0);

        when(courierProfileRepository.findById(COURIER_ID)).thenReturn(Optional.of(profile(COURIER_ID, 10.0)));
        when(courierRouteRepository.findUpcomingRoutes(eq(COURIER_ID), any())).thenReturn(List.of(
                route("SVO", "JFK", DEADLINE.plusDays(2)),
                route("LED", "CDG", DEADLINE.minusDays(1))));
        when(deliveryAvailability.getAvailableDeliveries()).thenReturn(List.of(matching, tooEarly, tooHeavy));

        assertThat(matchingService.findMatchingDeliveries(COURIER_ID)).containsExactly(matching);
    }

    @Test
    void reportsMissingProfileBeforeMakingTheDeliveryRequest() {
        when(courierProfileRepository.findById(COURIER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> matchingService.findMatchingDeliveries(COURIER_ID))
                .isInstanceOf(ProfileNotFoundException.class);
        verifyNoInteractions(deliveryAvailability, courierRouteRepository);
    }

    @Test
    void handlesLegacyProfileWithoutWeightLimit() {
        when(courierProfileRepository.findById(COURIER_ID)).thenReturn(Optional.of(profile(COURIER_ID, null)));
        when(courierRouteRepository.findUpcomingRoutes(eq(COURIER_ID), any()))
                .thenReturn(List.of(route("SVO", "JFK", DEADLINE)));
        when(deliveryAvailability.getAvailableDeliveries()).thenReturn(List.of(delivery(10L, DEADLINE, 3.0)));

        assertThat(matchingService.findMatchingDeliveries(COURIER_ID)).isEmpty();
    }

    @Test
    void sendsOnlyToCandidatesWhoCanCarryThePackage() {
        var event = event(4.0);
        when(courierRouteRepository.findProfilesForNotification(eq("SVO"), eq("JFK"), any(), eq(DEADLINE)))
                .thenReturn(List.of(profile(15L, 4.0), profile(16L, 3.0), profile(17L, null)));

        matchingService.findMatchingCouriers(event);

        verify(notificationPublisher).notifyMatchedCouriers(List.of(15L), event);
        verifyNoInteractions(deliveryAvailability);
    }

    @Test
    void usesAvailableDeliveryWeightForAnOlderEvent() {
        var event = event(null);
        when(courierRouteRepository.findProfilesForNotification(eq("SVO"), eq("JFK"), any(), eq(DEADLINE)))
                .thenReturn(List.of(profile(15L, 4.0)));
        when(deliveryAvailability.getAvailableDeliveries()).thenReturn(List.of(
                delivery(99L, DEADLINE, 1.0), delivery(event.deliveryId(), DEADLINE, 3.0)));

        matchingService.findMatchingCouriers(event);

        verify(notificationPublisher).notifyMatchedCouriers(List.of(15L), event);
    }

    private CourierProfile profile(Long userId, Double maxWeight) {
        return CourierProfile.builder().userId(userId).maxWeight(maxWeight).build();
    }

    private CourierRoute route(String fromAirport, String toAirport, LocalDate flightDate) {
        return CourierRoute.builder()
                .departureAirport(fromAirport)
                .arrivalAirport(toAirport)
                .flightDate(flightDate)
                .build();
    }

    private DeliveryDto delivery(Long id, LocalDate deadline, Double weight) {
        var delivery = new DeliveryDto();
        delivery.setId(id);
        delivery.setFromAirport("SVO");
        delivery.setToAirport("JFK");
        delivery.setDeliveryDeadline(deadline);
        delivery.setWeight(weight);
        return delivery;
    }

    private DeliveryMatchRequest event(Double weight) {
        return new DeliveryMatchRequest("DELIVERY_CREATED", 10L, null, 2L, null,
                "SVO", "JFK", DEADLINE, weight);
    }
}
