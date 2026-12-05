package com.globallogix.delivery.qr;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class QrPngRendererTest {
    @Test
    void rendersTheTokenAsAScannableQrCode() throws Exception {
        String token = "example-handover-token_42";
        byte[] png = new QrPngRenderer().render(token);

        var image = ImageIO.read(new ByteArrayInputStream(png));
        var bitmap = new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(image)));

        assertEquals(token, new QRCodeReader().decode(bitmap).getText());
    }
}
