package com.globallogix.delivery.unit;

import com.globallogix.delivery.controller.DeliveryController;
import com.globallogix.delivery.service.DeliveryCreator;
import com.globallogix.delivery.service.DeliveryLifecycle;
import com.globallogix.delivery.service.DeliveryQueries;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDate;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DeliveryControllerIpTest {

    private final DeliveryCreator creator = mock(DeliveryCreator.class);
    private final DeliveryLifecycle lifecycle = mock(DeliveryLifecycle.class);
    private final MockMvc api = MockMvcBuilders.standaloneSetup(
            new DeliveryController(creator, mock(DeliveryQueries.class), lifecycle)).build();

    @Test
    void createsDeliveryWithoutAnIpHeader() throws Exception {
        String request = """
                {"fromAirport":"SVO","toAirport":"LED","weight":1.0,"deliveryDeadline":"%s"}
                """.formatted(LocalDate.now().plusDays(2));

        api.perform(post("/api/deliveries")
                        .header("X-User-Id", 42L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isCreated());

        verify(creator).createDelivery(any(), eq(42L));
    }

    @Test
    void confirmsHandoverWithoutAnIpHeader() throws Exception {
        api.perform(post("/api/deliveries/7/confirm-handover").header("X-User-Id", 42L))
                .andExpect(status().isOk());

        verify(lifecycle).confirmDeliveryBySender(7L, 42L);
    }
}
