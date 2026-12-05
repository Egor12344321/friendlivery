package com.globallogix.delivery.qr;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.qrcode.QRCodeWriter;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

@Component
public class QrPngRenderer {
    private static final int SIZE_PIXELS = 300;

    public byte[] render(String contents) {
        try {
            var hints = Map.of(EncodeHintType.CHARACTER_SET, StandardCharsets.UTF_8.name());
            var matrix = new QRCodeWriter().encode(contents, BarcodeFormat.QR_CODE, SIZE_PIXELS, SIZE_PIXELS, hints);
            var png = new ByteArrayOutputStream();
            MatrixToImageWriter.writeToStream(matrix, "PNG", png);
            return png.toByteArray();
        } catch (WriterException | IOException failure) {
            throw new IllegalStateException("Could not render QR code as PNG", failure);
        }
    }
}
