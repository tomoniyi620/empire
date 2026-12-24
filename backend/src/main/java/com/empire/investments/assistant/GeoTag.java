package com.empire.investments.assistant;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

/**
 * Writes the GPS position into a JPEG as standard EXIF (the GPS fields any photo viewer or map app reads): latitude,
 * longitude, the UTC date and time of the fix and its accuracy in metres. A photo that already has EXIF is left as it is.
 */
public final class GeoTag {

    private GeoTag() {}

    public static byte[] withGps(byte[] jpeg, double lat, double lng, Double accuracyM, ZonedDateTime when) {
        if (jpeg == null || jpeg.length < 4 || (jpeg[0] & 0xFF) != 0xFF || (jpeg[1] & 0xFF) != 0xD8) return jpeg;
        if (Double.isNaN(lat) || Double.isNaN(lng) || Math.abs(lat) > 90 || Math.abs(lng) > 180) return jpeg;
        // after SOI, and after a JFIF APP0 if there is one; leave photos that already carry EXIF alone
        int at = 2;
        if ((jpeg[2] & 0xFF) == 0xFF && (jpeg[3] & 0xFF) == 0xE0 && jpeg.length > 6) at = 4 + (((jpeg[4] & 0xFF) << 8) | (jpeg[5] & 0xFF));
        if (at + 10 < jpeg.length && (jpeg[at] & 0xFF) == 0xFF && (jpeg[at + 1] & 0xFF) == 0xE1
                && new String(jpeg, at + 4, 4, StandardCharsets.US_ASCII).equals("Exif")) return jpeg;
        byte[] tiff = tiff(lat, lng, accuracyM, when.withZoneSameInstant(ZoneOffset.UTC));
        ByteArrayOutputStream out = new ByteArrayOutputStream(jpeg.length + tiff.length + 16);
        out.write(jpeg, 0, at);
        int len = 2 + 6 + tiff.length;
        out.write(0xFF); out.write(0xE1); out.write((len >> 8) & 0xFF); out.write(len & 0xFF);
        out.writeBytes("Exif\0\0".getBytes(StandardCharsets.US_ASCII));
        out.writeBytes(tiff);
        out.write(jpeg, at, jpeg.length - at);
        return out.toByteArray();
    }

    static final int GPS_IFD = 26, ENTRIES = 8, DATA = GPS_IFD + 2 + 12 * ENTRIES + 4;

    static byte[] tiff(double lat, double lng, Double acc, ZonedDateTime utc) {
        ByteBuffer b = ByteBuffer.allocate(DATA + 24 * 3 + 12 + 8).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) 'I').put((byte) 'I').putShort((short) 42).putInt(8);
        // IFD0: just the pointer to the GPS IFD
        b.putShort((short) 1);
        entry(b, 0x8825, 4, 1, GPS_IFD);
        b.putInt(0);
        int latAt = DATA, lngAt = latAt + 24, timeAt = lngAt + 24, dateAt = timeAt + 24, accAt = dateAt + 12;
        b.putShort((short) ENTRIES);
        b.putShort((short) 0x0000).putShort((short) 1).putInt(4).put((byte) 2).put((byte) 2).put((byte) 0).put((byte) 0);
        b.putShort((short) 0x0001).putShort((short) 2).putInt(2).put((byte) (lat >= 0 ? 'N' : 'S')).put((byte) 0).putShort((short) 0);
        entry(b, 0x0002, 5, 3, latAt);
        b.putShort((short) 0x0003).putShort((short) 2).putInt(2).put((byte) (lng >= 0 ? 'E' : 'W')).put((byte) 0).putShort((short) 0);
        entry(b, 0x0004, 5, 3, lngAt);
        entry(b, 0x0007, 5, 3, timeAt);
        entry(b, 0x001D, 2, 11, dateAt);
        entry(b, 0x001F, 5, 1, accAt);
        b.putInt(0);
        dms(b, Math.abs(lat));
        dms(b, Math.abs(lng));
        b.putInt(utc.getHour()).putInt(1).putInt(utc.getMinute()).putInt(1).putInt(utc.getSecond()).putInt(1);
        b.put(String.format("%04d:%02d:%02d", utc.getYear(), utc.getMonthValue(), utc.getDayOfMonth()).getBytes(StandardCharsets.US_ASCII)).put((byte) 0).put((byte) 0);
        double a = acc == null || acc < 0 ? 0 : acc;
        b.putInt((int) Math.round(a * 100)).putInt(100);
        return b.array();
    }

    private static void entry(ByteBuffer b, int tag, int type, int count, int value) {
        b.putShort((short) tag).putShort((short) type).putInt(count).putInt(value);
    }

    private static void dms(ByteBuffer b, double v) {
        int d = (int) v;
        double m = (v - d) * 60;
        int mi = (int) m;
        long s = Math.round((m - mi) * 60 * 10000);
        b.putInt(d).putInt(1).putInt(mi).putInt(1).putInt((int) s).putInt(10000);
    }

    /** Reads back the latitude and longitude written above (for tests and the log view). */
    static double[] read(byte[] jpeg) {
        for (int i = 2; i + 10 < jpeg.length; i++)
            if ((jpeg[i] & 0xFF) == 0xFF && (jpeg[i + 1] & 0xFF) == 0xE1 && new String(jpeg, i + 4, 4, StandardCharsets.US_ASCII).equals("Exif")) {
                ByteBuffer t = ByteBuffer.wrap(jpeg, i + 10, jpeg.length - i - 10).slice().order(ByteOrder.LITTLE_ENDIAN);
                double lat = rat3(t, DATA) * (t.get(GPS_IFD + 2 + 12 + 8) == 'S' ? -1 : 1);
                double lng = rat3(t, DATA + 24) * (t.get(GPS_IFD + 2 + 36 + 8) == 'W' ? -1 : 1);
                return new double[]{lat, lng};
            }
        return null;
    }

    private static double rat3(ByteBuffer t, int at) {
        double d = (double) t.getInt(at) / t.getInt(at + 4), m = (double) t.getInt(at + 8) / t.getInt(at + 12), s = (double) t.getInt(at + 16) / t.getInt(at + 20);
        return d + m / 60 + s / 3600;
    }
}
