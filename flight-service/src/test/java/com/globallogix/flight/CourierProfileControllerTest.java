package com.globallogix.flight;

import com.globallogix.flight.controller.CourierProfileController;
import com.globallogix.flight.dto.CreateCourierProfileRequest;
import com.globallogix.flight.entity.CourierProfile;
import com.globallogix.flight.service.CourierProfiles;
import com.globallogix.flight.service.CourierRoutes;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class CourierProfileControllerTest {
    @Mock
    private CourierProfiles profiles;

    @Mock
    private CourierRoutes routes;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new CourierProfileController(profiles, routes)).build();
    }

    @Test
    void createsProfileWithoutVerificationHeader() throws Exception {
        when(profiles.createOrUpdateProfile(eq(7L), any(CreateCourierProfileRequest.class)))
                .thenReturn(CourierProfile.builder().userId(7L).maxWeight(8.0).build());

        mvc.perform(post("/api/couriers/profile")
                        .header("X-User-Id", 7L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"maxWeight": 8, "notificationEnabled": true}
                                """))
                .andExpect(status().isOk());
    }

    @Test
    void rejectsProfileWithoutWeightLimit() throws Exception {
        mvc.perform(post("/api/couriers/profile")
                        .header("X-User-Id", 7L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(profiles);
    }
}
