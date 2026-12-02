package com.globallogix.flight.service;

import com.globallogix.flight.dto.CourierRouteRequest;
import com.globallogix.flight.entity.CourierRoute;

import java.util.List;

public interface CourierRoutes {

    CourierRoute createRoute(Long userId, CourierRouteRequest request);

    List<CourierRoute> getUserRoutes(Long userId);
}
