package com.globallogix.controller;

import com.globallogix.service.payment.PaymentOperations;
import com.globallogix.service.payment.PaymentOperations.PickupPaymentStatus;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PaymentHoldControllerTest {
    private static final String PATH = "/internal/payments/deliveries/42/pickup-capture";
    private static final String HEADER = "X-Payment-Pickup-Token";

    private final PaymentOperations payments = mock(PaymentOperations.class);
    private final MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new PaymentHoldController(payments, "test-token")).build();

    @Test
    void deniesPickupCaptureWithWrongToken() throws Exception {
        mvc.perform(post(PATH).param("courierId", "7").header(HEADER, "wrong-token"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(payments);
    }

    @Test
    void returnsCaptureStatusToTheDeliveryService() throws Exception {
        when(payments.captureForPickup(42L, 7L)).thenReturn(PickupPaymentStatus.CAPTURED);

        mvc.perform(post(PATH).param("courierId", "7").header(HEADER, "test-token"))
                .andExpect(status().isOk())
                .andExpect(content().string("\"CAPTURED\""));
    }
}
