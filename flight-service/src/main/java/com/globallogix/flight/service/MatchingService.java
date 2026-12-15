package com.globallogix.flight.service;

import com.globallogix.flight.dto.DeliveryDto;
import com.globallogix.flight.entity.CourierProfile;
import com.globallogix.flight.entity.CourierRoute;
import com.globallogix.flight.exception.custom_exceptions.ProfileNotFoundException;
import com.globallogix.flight.repository.CourierProfileRepository;
import com.globallogix.flight.repository.CourierRouteRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
@Slf4j
public class MatchingService implements MatchingOperations {
    private final DeliveryAvailability deliveryAvailability;
    private final CourierProfileRepository courierProfileRepository;
    private final CourierRouteRepository courierRouteRepository;
    private final CourierNotificationPublisher notificationPublisher;

    @Override
    public List<DeliveryDto> findMatchingDeliveries(Long courierId) {
        CourierProfile profile = courierProfileRepository.findById(courierId)
                .orElseThrow(() -> new ProfileNotFoundException("Профиль курьера " + courierId + " не найден"));

        List<CourierRoute> routes = courierRouteRepository.findUpcomingRoutes(courierId, LocalDate.now());
        if (routes.isEmpty()) {
            return List.of();
        }

        List<DeliveryDto> matches = deliveryAvailability.getAvailableDeliveries().stream()
                .filter(delivery -> canCarry(profile, delivery.getWeight()))
                .filter(delivery -> routes.stream().anyMatch(route -> matchesRoute(delivery, route)))
                .toList();
        log.debug("Подбор доставок завершён: courierId={}, matches={}", courierId, matches.size());
        return matches;
    }

    private boolean matchesRoute(DeliveryDto delivery, CourierRoute route) {
        // Аэропорты и дедлайн должны совпасть для одного рейса.
        return delivery.getDeliveryDeadline() != null
                && route.getDepartureAirport().equals(delivery.getFromAirport())
                && route.getArrivalAirport().equals(delivery.getToAirport())
                && !route.getFlightDate().isAfter(delivery.getDeliveryDeadline());
    }

    @Override
    public void findMatchingCouriers(DeliveryMatchRequest delivery) {
        List<CourierProfile> candidates = courierRouteRepository.findProfilesForNotification(
                delivery.fromAirport(), delivery.toAirport(), LocalDate.now(), delivery.deliveryDeadline());
        if (candidates.isEmpty()) {
            log.debug("Нет подходящих рейсов с включёнными уведомлениями: deliveryId={}", delivery.deliveryId());
            return;
        }

        Double weight = findDeliveryWeight(delivery);
        if (weight == null) {
            log.debug("Доставка из старого события недоступна или её вес неизвестен: deliveryId={}",
                    delivery.deliveryId());
            return;
        }

        List<Long> courierIds = candidates.stream()
                .filter(profile -> canCarry(profile, weight))
                .map(CourierProfile::getUserId)
                .toList();
        notificationPublisher.notifyMatchedCouriers(courierIds, delivery);
        log.debug("Подбор курьеров завершён: deliveryId={}, recipients={}", delivery.deliveryId(), courierIds.size());
    }

    private Double findDeliveryWeight(DeliveryMatchRequest delivery) {
        if (delivery.weight() != null) {
            return delivery.weight();
        }

        // В событиях до обновления веса нет. Берём его только у ещё доступной заявки.
        return deliveryAvailability.getAvailableDeliveries().stream()
                .filter(available -> Objects.equals(available.getId(), delivery.deliveryId()))
                .map(DeliveryDto::getWeight)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private boolean canCarry(CourierProfile profile, Double weight) {
        Double maxWeight = profile.getMaxWeight();
        return weight != null && maxWeight != null && weight <= maxWeight;
    }
}
