package com.globallogix.flight.service;


import com.globallogix.flight.dto.DeliveryDto;
import com.globallogix.flight.entity.CourierProfile;
import com.globallogix.flight.entity.CourierRoute;
import com.globallogix.flight.exception.custom_exceptions.RoutesNotFoundException;
import com.globallogix.flight.repository.CourierProfileRepository;
import com.globallogix.flight.repository.CourierRouteRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j

public class MatchingService implements MatchingOperations {
    private final DeliveryAvailability deliveryAvailability;
    private final CourierProfileRepository courierProfileRepository;
    private final CourierRouteRepository courierRouteRepository;
    private final CourierNotificationPublisher notificationPublisher;

    @Override
    public List<DeliveryDto> findMatchingDeliveries(Long courierId){
        log.debug("MATCHING-SERVICE: Поиск подходящих заявок для курьера: {}", courierId);
        CourierProfile profile = courierProfileRepository.findById(courierId)
                .orElseThrow(() -> new RuntimeException("Courier`s profile not found"));
        List<CourierRoute> routes = courierRouteRepository.findByUserId(courierId)
                .orElseThrow(() -> new RoutesNotFoundException("Courier`s routes not found"));

        List<DeliveryDto> allDeliveries = deliveryAvailability.getAvailableDeliveries();
        log.info("Получено {} доступных заявок", allDeliveries.size());
        return allDeliveries.stream()
                .filter(delivery -> matchesRoutes(delivery, routes))
                .filter(delivery -> matchesWeight(delivery, profile))
                .filter(delivery -> matchesAirports(delivery, routes))
                .collect(Collectors.toList());
    }

    public boolean matchesAirports(DeliveryDto delivery, List<CourierRoute> routes) {
        boolean matches = routes.stream()
                .anyMatch(route ->
                        route.getDepartureAirport().equals(delivery.getFromAirport())
                                && route.getArrivalAirport().equals(delivery.getToAirport())
                );

        log.debug("Маршрут {}->{}: {}",
                delivery.getFromAirport(), delivery.getToAirport(),
                matches ? "СОВПАЛ" : "НЕ СОВПАЛ");
        return matches;
    }

    public boolean matchesWeight(DeliveryDto delivery, CourierProfile profile) {
        boolean matches = delivery.getWeight() <= profile.getMaxWeight();

        log.debug("Вес заявки {}кг vs курьер {}кг: {}",
                delivery.getWeight(), profile.getMaxWeight(),
                matches ? "ПОДХОДИТ" : "СЛИШКОМ ТЯЖЕЛО");
        return matches;
    }

    public boolean matchesRoutes(DeliveryDto delivery, List<CourierRoute> routes) {
        boolean matches = routes.stream()
                .anyMatch(route ->
                        route.getFlightDate().isBefore(delivery.getDeliveryDeadline())
                                || route.getFlightDate().isEqual(delivery.getDeliveryDeadline())
                );

        log.debug("Дедлайн доставки {}: {}",
                delivery.getDeliveryDeadline(),
                matches ? "УСПЕВАЕТ" : "НЕ УСПЕВАЕТ");
        return matches;
    }


    @Override
    public void findMatchingCouriers(DeliveryMatchRequest delivery) {
        log.debug("Matching couriers started for delivery: {}", delivery.deliveryId());
        List<CourierRoute> routes = courierRouteRepository.findAll();
        if (routes.isEmpty()) {
            log.info("No courier routes found");
            return;
        }
        log.info("Найдено всего routes: {}", routes.size());
        for (CourierRoute route : routes) {
            log.info("Route: {}, fromAirport: {}, toAirport: {}; Delivery: fromAirport: {}, toAirport: {}", route.getId(), route.getDepartureAirport(), route.getArrivalAirport(), delivery.fromAirport(), delivery.toAirport());

            if (route.getDepartureAirport().equals(delivery.fromAirport()) &&
                    route.getArrivalAirport().equals(delivery.toAirport()) && delivery.deliveryDeadline().isAfter(route.getFlightDate())) {
                log.info("Detect match route: {}", route.getId());
                log.info("Notification to matched courier creation: {}", route.getUserId());
                notificationPublisher.notifyMatchedCourier(route.getUserId(), delivery);
            }
        }
    }

}
