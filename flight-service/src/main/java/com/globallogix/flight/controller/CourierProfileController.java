package com.globallogix.flight.controller;


import com.globallogix.flight.dto.CourierRouteRequest;
import com.globallogix.flight.dto.CreateCourierProfileRequest;
import com.globallogix.flight.entity.CourierProfile;
import com.globallogix.flight.entity.CourierRoute;
import com.globallogix.flight.service.CourierProfiles;
import com.globallogix.flight.service.CourierRoutes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/couriers")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Courier Profile management")
public class CourierProfileController {
    private final CourierProfiles courierProfileService;
    private final CourierRoutes courierRouteService;

    @PostMapping("/profile")
    @Operation(description = "Создать или обновить профиль курьера")
    public CourierProfile createProfile(@RequestHeader("X-User-Id") Long userId,
                                        @RequestBody @Valid CreateCourierProfileRequest request) {
        return courierProfileService.createOrUpdateProfile(userId, request);
    }
    @GetMapping("/profile")
    @Operation(description = "Получить профиль курьера по id")
    public CourierProfile getProfile(@RequestHeader("X-User-Id") Long userId) {

        return courierProfileService.getProfile(userId);
    }
    @PostMapping("/routes")
    @Operation(description = "Создать путь для пользователя по id, по которому он хочет взять посылку")
    public CourierRoute createRoute(@RequestHeader("X-User-Id") Long userId,
                                    @RequestBody @Valid CourierRouteRequest request) {
        log.debug("FLIGHT-CONTROLLER: Create rout started");
        return courierRouteService.createRoute(userId, request);
    }
    @GetMapping("/routes")
    @Operation(description = "Получить все созданные пути курьера по id")
    public List<CourierRoute> getUserRoutes(@RequestHeader("X-User-Id") Long userId) {
        log.info("FLIGHT-CONTROLLER: Getting user's {} routes started", userId);
        return courierRouteService.getUserRoutes(userId);
    }
}
