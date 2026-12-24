package com.empire.investments.assistant;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.*;

class GeoTagTest {

    static byte[] jpeg() throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB), "jpg", o);
        return o.toByteArray();
    }

    @Test
    void writesGpsThatReadsBackAndStillOpens() throws Exception {
        byte[] in = jpeg();
        byte[] out = GeoTag.withGps(in, 6.524379, 3.379206, 12.0, ZonedDateTime.of(2026, 12, 23, 14, 5, 0, 0, ZoneId.of("Africa/Lagos")));
        assertTrue(out.length > in.length);
        double[] ll = GeoTag.read(out);
        assertNotNull(ll);
        assertEquals(6.524379, ll[0], 1e-6);
        assertEquals(3.379206, ll[1], 1e-6);
        assertNotNull(ImageIO.read(new ByteArrayInputStream(out)), "the photo still opens");
        assertTrue(new String(out, java.nio.charset.StandardCharsets.ISO_8859_1).contains("2026:12:23"));
    }

    @Test
    void southWestAndNotTwice() throws Exception {
        byte[] out = GeoTag.withGps(jpeg(), -1.5, -0.25, null, ZonedDateTime.now());
        double[] ll = GeoTag.read(out);
        assertEquals(-1.5, ll[0], 1e-6);
        assertEquals(-0.25, ll[1], 1e-6);
        assertArrayEquals(out, GeoTag.withGps(out, 2, 2, 5.0, ZonedDateTime.now()), "already tagged: left alone");
        byte[] notJpeg = {1, 2, 3, 4, 5};
        assertArrayEquals(notJpeg, GeoTag.withGps(notJpeg, 1, 1, 1.0, ZonedDateTime.now()));
    }
}
