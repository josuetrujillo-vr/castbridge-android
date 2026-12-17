package dev.castbridge;

import java.io.ByteArrayOutputStream;
import java.util.ArrayDeque;
import java.util.Locale;

// Single writer. Only completed MPEG-TS segments are exposed to HTTP clients.
final class LiveStream {
    static final String MIME = "application/vnd.apple.mpegurl";
    private record Segment(int number, double seconds, byte[] data) {}
    private final ArrayDeque<Segment> window = new ArrayDeque<>();
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final int[] continuity = new int[259];
    private long start = -1;
    private int sequence;

    synchronized String playlist() {
        if (window.isEmpty()) return null;
        StringBuilder list = new StringBuilder("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:3\n");
        list.append("#EXT-X-MEDIA-SEQUENCE:").append(window.getFirst().number).append('\n');
        for (Segment s : window)
            list.append(String.format(Locale.US, "#EXTINF:%.3f,\n%d.ts\n", s.seconds, s.number));
        return list.toString();
    }

    synchronized byte[] segment(String name) {
        for (Segment s : window) if (name.equals(s.number + ".ts")) return s.data;
        return null;
    }

    private synchronized void publish(long time) {
        window.add(new Segment(sequence++, (time - start) / 1e6, out.toByteArray()));
        if (window.size() > 7) window.removeFirst();
        out.reset();
    }

    void video(long us, boolean key, byte[] config, byte[] data) {
        if (key && (start < 0 || us - start >= 1500000)) {
            if (start >= 0) publish(us);
            start = us;
            // PAT -> PMT PID 256. PMT -> AVC 257, AAC 258, PCR on audio.
            table(0, 0,176,13,0,1,193,0,0,0,1,225,0);
            table(256, 2,176,23,0,1,193,0,0,225,2,240,0,27,225,1,240,0,15,225,2,240,0);
        }
        if (start < 0) return;
        ByteArrayOutputStream frame = new ByteArrayOutputStream();
        append(frame, 0,0,0,1,9,240);
        if (key) frame.write(config, 0, config.length);
        frame.write(data, 0, data.length);
        pes(257, us, frame.toByteArray());
    }

    void audio(long us, byte[] aac) {
        if (start < 0 || us < start) return;
        int n = aac.length + 7;
        ByteArrayOutputStream frame = new ByteArrayOutputStream(n);
        // ADTS AAC-LC, 48 kHz stereo
        append(frame, 255,241,76,128 | n >> 11,n >> 3,(n << 5) | 31,252);
        frame.write(aac, 0, aac.length);
        pes(258, us, frame.toByteArray());
    }

    private static void append(ByteArrayOutputStream dst, int... values) {
        for (int value : values) dst.write(value);
    }

    private void table(int pid, int... values) {
        int crc = -1;
        ByteArrayOutputStream section = new ByteArrayOutputStream();
        section.write(0);
        for (int value : values) {
            section.write(value);
            crc ^= value << 24;
            for (int bit = 0; bit < 8; bit++)
                crc = (crc << 1) ^ (crc < 0 ? 0x04c11db7 : 0);
        }
        append(section, crc >>> 24, crc >>> 16, crc >>> 8, crc);
        packets(pid, section.toByteArray(), -1);
    }

    private void pes(int pid, long us, byte[] frame) {
        if (out.size() > 4 * 1024 * 1024)
            throw new IllegalStateException("No se recibió un cuadro clave a tiempo");
        long clock = us * 9 / 100;
        long pts = clock + 45000;
        int length = pid == 257 ? 0 : frame.length + 8;
        ByteArrayOutputStream pes = new ByteArrayOutputStream();
        append(pes, 0,0,1,pid == 257 ? 224 : 192,length >> 8,length,128,128,5,
            33 | (int)(pts >> 29) & 14, (int)(pts >> 22), (int)(pts >> 14) | 1,
            (int)(pts >> 7), (int)(pts << 1) | 1);
        pes.write(frame, 0, frame.length);
        packets(pid, pes.toByteArray(), pid == 258 ? clock : -1);
    }

    private void packets(int pid, byte[] bytes, long clock) {
        for (int offset = 0; offset < bytes.length;) {
            boolean pcr = offset == 0 && clock >= 0;
            int size = Math.min(pcr ? 176 : 184, bytes.length - offset);
            int pad = 184 - size;
            append(out, 71, (offset == 0 ? 64 : 0) | pid >> 8, pid,
                (pad > 0 ? 48 : 16) | (continuity[pid]++ & 15));
            if (pad > 0) out.write(pad - 1);
            if (pad > 1) out.write(pcr ? 16 : 0);
            if (pcr) append(out, (int)(clock >> 25), (int)(clock >> 17), (int)(clock >> 9),
                (int)(clock >> 1), (int)(clock << 7) | 126, 0);
            for (int i = pcr ? 8 : 2; i < pad; i++) out.write(255);
            out.write(bytes, offset, size);
            offset += size;
        }
    }
}
