package dev.castbridge;

import fi.iki.elonen.NanoHTTPD;
import java.io.*;
import java.security.SecureRandom;
import java.util.Locale;
import static fi.iki.elonen.NanoHTTPD.Response.Status.*;

final class Relay extends NanoHTTPD {
    interface Source { InputStream open() throws IOException; }

    final String path = "/" + String.format(Locale.US, "%012d",
        new SecureRandom().nextLong() & 0xffffffffffL);
    final String mime;
    final Source file;
    final long length;
    volatile byte[] frame;
    LiveStream live;

    Relay(String host, Source file, String mime, long length) {
        super(host, 8090);
        this.file = file;
        this.mime = mime;
        this.length = length;
    }

    @Override public Response serve(IHTTPSession session) {
        Response response = route(session);
        response.addHeader("Cache-Control", "no-store");
        response.addHeader("Referrer-Policy", "no-referrer");
        response.addHeader("X-Content-Type-Options", "nosniff");
        response.addHeader("Access-Control-Allow-Origin", "*");
        response.addHeader("Access-Control-Allow-Headers", "Range");
        response.addHeader("Access-Control-Allow-Methods", "GET, HEAD, OPTIONS");
        return response;
    }

    private Response route(IHTTPSession session) {
        Method method = session.getMethod();
        if (method == Method.OPTIONS) return newFixedLengthResponse("");
        if (method != Method.GET && method != Method.HEAD)
            return newFixedLengthResponse(METHOD_NOT_ALLOWED, MIME_PLAINTEXT, "");
        String uri = session.getUri();
        if (live != null && uri.startsWith(path + "/")) {
            String name = uri.substring(path.length() + 1);
            if ("live.m3u8".equals(name)) {
                String list = live.playlist();
                return list == null ? newFixedLengthResponse(SERVICE_UNAVAILABLE, MIME_PLAINTEXT, "")
                    : newFixedLengthResponse(OK, LiveStream.MIME, list);
            }
            byte[] segment = live.segment(name);
            if (segment == null) return newFixedLengthResponse(NOT_FOUND, MIME_PLAINTEXT, "");
            return newFixedLengthResponse(OK, "video/mp2t", new ByteArrayInputStream(segment), segment.length);
        }
        if (uri.equals(path)) {
            String url = path + "/media";
            String player = live != null ? "<video controls autoplay src=\'" + path + "/live.m3u8\'></video>" : file == null
                ? "<img id='screen'><script>const s=document.getElementById('screen');"
                  + "function refresh(){s.src='" + url + "?t='+Date.now()}"
                  + "s.onload=()=>setTimeout(refresh,100);s.onerror=()=>setTimeout(refresh,900);refresh()</script>"
                : mime.startsWith("video/")
                    ? "<video controls autoplay src='" + url + "'></video>"
                    : "<img src='" + url + "'>";
            return newFixedLengthResponse(OK, MIME_HTML,
                "<style>body{margin:0;background:black}img,video{width:100%;height:100%;object-fit:contain}</style>" + player);
        }
        if (!uri.equals(path + "/media"))
            return newFixedLengthResponse(NOT_FOUND, MIME_PLAINTEXT, "");
        if (file == null) {
            byte[] current = frame;
            if (current == null) return newFixedLengthResponse(SERVICE_UNAVAILABLE, MIME_PLAINTEXT, "");
            return newFixedLengthResponse(OK, mime, new ByteArrayInputStream(current), current.length);
        }
        try {
            return stream(session.getHeaders().get("range"));
        } catch (IOException | SecurityException e) {
            return newFixedLengthResponse(INTERNAL_ERROR, MIME_PLAINTEXT, "Archivo inaccesible");
        }
    }

    Response stream(String range) throws IOException {
        long start = 0, end = length - 1;
        if (range != null) {
            try {
                if (!range.matches("bytes=[0-9]*-[0-9]*")) throw new IllegalArgumentException();
                String[] parts = range.substring(6).split("-", -1);
                if (parts[0].isEmpty()) start = Math.max(0, length - Long.parseLong(parts[1]));
                else {
                    start = Long.parseLong(parts[0]);
                    if (!parts[1].isEmpty()) end = Math.min(end, Long.parseLong(parts[1]));
                }
                if (start > end) throw new IllegalArgumentException();
            } catch (IllegalArgumentException e) {
                Response invalid = newFixedLengthResponse(RANGE_NOT_SATISFIABLE, MIME_PLAINTEXT, "");
                invalid.addHeader("Content-Range", "bytes */" + length);
                return invalid;
            }
        }
        InputStream input = file.open();
        if (input == null) throw new IOException();
        try {
            for (long left = start; left > 0;) {
                long skipped = input.skip(left);
                if (skipped <= 0) throw new EOFException();
                left -= skipped;
            }
            Response response = newFixedLengthResponse(range == null ? OK : PARTIAL_CONTENT,
                mime, input, end - start + 1);
            response.addHeader("Accept-Ranges", "bytes");
            if (range != null) response.addHeader("Content-Range", "bytes " + start + "-" + end + "/" + length);
            return response;
        } catch (IOException e) {
            input.close();
            throw e;
        }
    }
}
