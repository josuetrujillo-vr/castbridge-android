package dev.castbridge;

import org.junit.*;
import static org.junit.Assert.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

public class BridgeTest {
    private Relay relay;

    @After public void stop() {
        if (relay != null && relay.isAlive()) relay.stop();
    }

    private HttpURLConnection get(String path, String range) throws Exception {
        HttpURLConnection connection = (HttpURLConnection)
            new URL("http://127.0.0.1:8090" + path).openConnection();
        connection.setReadTimeout(3000);
        if (range != null) connection.setRequestProperty("Range", range);
        return connection;
    }

    private String body(HttpURLConnection connection) throws Exception {
        try (InputStream input = connection.getInputStream()) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test public void servesOnlySelectedFileAndHonorsByteRanges() throws Exception {
        relay = new Relay("127.0.0.1", () -> new ByteArrayInputStream("012345".getBytes()), "video/mp4", 6);
        relay.start();
        String media = relay.path + "/media";
        assertEquals(404, get("/media", null).getResponseCode());
        assertTrue(body(get(relay.path, null)).contains("<video"));
        assertEquals("012345", body(get(media, null)));
        HttpURLConnection part = get(media, "bytes=1-3");
        assertEquals(206, part.getResponseCode());
        assertEquals("bytes 1-3/6", part.getHeaderField("Content-Range"));
        assertEquals("123", body(part));
        assertEquals("45", body(get(media, "bytes=-2")));
        assertEquals("345", body(get(media, "bytes=3-")));
        for (String invalid : new String[]{"bytes=7-", "bytes=-0", "bytes=2-1", "bytes=0-1,2-4"})
            assertEquals(416, get(media, invalid).getResponseCode());
    }

    @Test public void servesLatestFrameOnly() throws Exception {
        relay = new Relay("127.0.0.1", null, "image/jpeg", 0);
        relay.start();
        String path = relay.path + "/media?t=1";
        assertEquals(503, get(path, null).getResponseCode());
        relay.frame = "frame".getBytes();
        assertEquals("frame", body(get(path, null)));
    }

    @Test public void livePlaylistRotatesAndServesTransportPackets() throws Exception {
        relay = new Relay("127.0.0.1", null, LiveStream.MIME, 0);
        relay.live = new LiveStream();
        relay.start();
        String path = relay.path + "/";
        assertEquals(503, get(path + "live.m3u8", null).getResponseCode());
        for (int i = 0; i <= 8; i++) {
            relay.live.video(i * 2000000L, true, new byte[0], new byte[400]);
            relay.live.audio(i * 2000000L, new byte[100]);
        }
        String list = body(get(path + "live.m3u8", null));
        assertTrue(list.contains("#EXT-X-MEDIA-SEQUENCE:1"));
        assertTrue(list.endsWith("7.ts\n"));
        assertEquals(404, get(path + "0.ts", null).getResponseCode());
        HttpURLConnection ts = get(path + "7.ts", null);
        assertEquals("video/mp2t", ts.getContentType());
        byte[] packets = ts.getInputStream().readAllBytes();
        assertEquals(0, packets.length % 188);
        for (int i = 0; i < packets.length; i += 188) assertEquals(71, packets[i]);
    }

    @Test public void powerFramesUseExpectedBitOrder() {
        for (Remote profile : Remote.values()) {
            int[] pattern = profile.pattern(Remote.Key.POWER);
            assertEquals(67, pattern.length);
            assertEquals(profile == Remote.LG ? 9000 : 4500, pattern[0]);
            int bits = 0;
            for (int i = 3; i < pattern.length; i += 2)
                bits = bits << 1 | (pattern[i] == 1690 ? 1 : 0);
            assertEquals(profile == Remote.LG ? 0x20df10ef : 0xe0e040bf, bits);
        }
    }
}
