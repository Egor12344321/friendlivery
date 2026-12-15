package com.globallogix.flight.repository;

import com.globallogix.flight.entity.CourierProfile;
import com.globallogix.flight.entity.CourierRoute;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface CourierRouteRepository extends JpaRepository<CourierRoute, Long> {
    Optional<List<CourierRoute>> findByUserId(Long userId);

    @Query("""
            select route from CourierRoute route
            where route.userId = :userId and route.isActive = true and route.flightDate >= :today
            """)
    List<CourierRoute> findUpcomingRoutes(@Param("userId") Long userId, @Param("today") LocalDate today);

    @Query("""
            select distinct profile
            from CourierRoute route, CourierProfile profile
            where profile.userId = route.userId
              and profile.notificationEnabled = true
              and route.isActive = true
              and route.departureAirport = :fromAirport
              and route.arrivalAirport = :toAirport
              and route.flightDate between :today and :deadline
            """)
    List<CourierProfile> findProfilesForNotification(@Param("fromAirport") String fromAirport,
                                                     @Param("toAirport") String toAirport,
                                                     @Param("today") LocalDate today,
                                                     @Param("deadline") LocalDate deadline);
}
