package com.globallogix.delivery.controller;

import com.globallogix.delivery.qr.QrPngRenderer;
import com.globallogix.delivery.service.DeliveryHandoverService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/deliveries")
@RequiredArgsConstructor
@Slf4j
public class DeliveryHandoverQrController {
    private final DeliveryHandoverService handoverService;
    private final QrPngRenderer qrRenderer;

    @PostMapping(value = "/{deliveryId}/handover-qr", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> issueQr(@PathVariable Long deliveryId, @RequestHeader("X-User-Id") Long senderId) {
        String token = handoverService.issueToken(deliveryId, senderId);
        byte[] png = qrRenderer.render(token);
        log.info("Issued handover QR: deliveryId={}, senderId={}", deliveryId, senderId);
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).cacheControl(CacheControl.noStore()).body(png);
    }
}
