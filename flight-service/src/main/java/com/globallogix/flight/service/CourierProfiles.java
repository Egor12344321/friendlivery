package com.globallogix.flight.service;

import com.globallogix.flight.dto.CreateCourierProfileRequest;
import com.globallogix.flight.entity.CourierProfile;

public interface CourierProfiles {

    CourierProfile createOrUpdateProfile(Long userId, CreateCourierProfileRequest request);

    CourierProfile getProfile(Long userId);
}
