package dev.castbridge;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.content.res.AssetFileDescriptor;
import android.graphics.*;
import android.hardware.display.*;
import android.media.*;
import android.media.projection.*;
import android.net.*;
import android.os.*;
import android.util.DisplayMetrics;
import android.widget.Toast;
import java.io.*;
import java.net.*;
import java.util.Arrays;

public class Share extends Service {
    static String url, mime;
    static boolean mirroring;
    static Runnable changed;
    static CastOutput output;
    private Relay relay;
    private static LiveStream stream;
    static boolean ready() { return !live() || (stream != null && stream.playlist() != null); }
    private Playback playback;
    static boolean live() { return LiveStream.MIME.equals(mime); }
    static String mediaUrl() { return url + (live() ? "/live.m3u8" : "/media"); }
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private HandlerThread worker;
    private long last;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if ("stop".equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (relay != null) return START_NOT_STICKY;
        Uri uri = intent.getData();
        try {
            mirroring = uri == null;
            foreground(mirroring);
            String host = wifiHost(this);
            if (uri == null) {
                mime = intent.getBooleanExtra("audio", false) ? LiveStream.MIME : "image/jpeg";
                relay = new Relay(host, null, mime, 0);
                capture(intent.getParcelableExtra("grant"), relay);
            } else {
                ContentResolver resolver = getContentResolver();
                mime = resolver.getType(uri);
                if (!Arrays.asList("image/jpeg","image/png","image/webp","video/mp4","video/webm").contains(mime))
                    throw new ShareError("Elige JPEG, PNG, WebP, MP4 o WebM");
                try (AssetFileDescriptor descriptor = resolver.openAssetFileDescriptor(uri, "r")) {
                    if (descriptor == null || descriptor.getLength() <= 0)
                        throw new ShareError("Descarga primero el archivo al teléfono");
                    relay = new Relay(host, () -> resolver.openInputStream(uri), mime, descriptor.getLength());
                }
            }
            relay.start(10000, false);
            url = "http://" + host + ":8090" + relay.path;
            if (changed != null) changed.run();
        } catch (Exception e) {
            String reason = e instanceof ShareError ? e.getMessage()
                : "No se pudo compartir. Revisa los permisos y la conexión Wi-Fi.";
            Toast.makeText(this, reason, Toast.LENGTH_LONG).show();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private static class ShareError extends IOException {
        ShareError(String reason) { super(reason); }
    }

    static String wifiHost(Context context) throws IOException {
        ConnectivityManager cm = context.getSystemService(ConnectivityManager.class);
        Network network = cm.getActiveNetwork();
        NetworkCapabilities caps = cm.getNetworkCapabilities(network);
        LinkProperties link = cm.getLinkProperties(network);
        if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && link != null)
            for (LinkAddress address : link.getLinkAddresses())
                if (address.getAddress() instanceof Inet4Address)
                    return address.getAddress().getHostAddress();
        throw new ShareError("Conecta el teléfono a Wi-Fi con IPv4");
    }

    private void foreground(boolean screen) {
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel("share", "Transmisión", NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 0,
            new Intent(this, Share.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        Notification note = new Notification.Builder(this, "share")
            .setContentTitle(screen ? "Compartiendo pantalla" : "Compartiendo archivo")
            .setSmallIcon(android.R.drawable.ic_menu_share).setOngoing(true)
            .addAction(new Notification.Action.Builder(null, "Detener", stop).build()).build();
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(1, note, screen ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                : ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        else startForeground(1, note);
    }

    private void capture(Intent grant, Relay target) throws Exception {
        projection = getSystemService(MediaProjectionManager.class)
            .getMediaProjection(Activity.RESULT_OK, grant);
        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() {
                if (relay == target) stopSelf();
            }
        }, new Handler(getMainLooper()));
        if (live() && Build.VERSION.SDK_INT >= 29) {
            playback = new Playback();
            stream = target.live = new LiveStream();
            playback.start(this, projection, target.live, () -> new Handler(getMainLooper()).post(() -> {
                if (relay == target) {
                    Toast.makeText(this, "Falló el codificador. Prueba sin audio.", Toast.LENGTH_LONG).show();
                    stopSelf();
                }
            }));
            return;
        }
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        float scale = Math.min(1f, 1280f / Math.max(metrics.widthPixels, metrics.heightPixels));
        int w = Math.round(metrics.widthPixels * scale);
        int h = Math.round(metrics.heightPixels * scale);
        worker = new HandlerThread("jpeg");
        worker.start();
        reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2);
        reader.setOnImageAvailableListener(source -> {
            try (Image image = source.acquireLatestImage()) {
                long now = SystemClock.elapsedRealtime();
                if (image == null || now - last < 130) return;
                last = now;
                Image.Plane plane = image.getPlanes()[0];
                Bitmap padded = Bitmap.createBitmap(plane.getRowStride()/plane.getPixelStride(),
                    h, Bitmap.Config.ARGB_8888);
                padded.copyPixelsFromBuffer(plane.getBuffer());
                Bitmap cropped = Bitmap.createBitmap(padded, 0, 0, w, h);
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                cropped.compress(Bitmap.CompressFormat.JPEG, 70, bytes);
                target.frame = bytes.toByteArray();
                cropped.recycle();
                if (padded != cropped) padded.recycle();
            } catch (IllegalStateException ignored) {
                // The session may close while a callback is queued.
            }
        }, new Handler(worker.getLooper()));
        display = projection.createVirtualDisplay("CastBridge", w, h, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, null);
    }

    @Override public void onDestroy() {
        CastOutput ending = output;
        output = null;
        try {
            if (ending != null) ending.stop();
        } catch (RuntimeException e) {
            Toast.makeText(this, "Revisa la TV. No se pudo confirmar el cierre de Cast.", Toast.LENGTH_LONG).show();
        }
        stream = null;
        url = null;
        mime = null;
        if (relay != null) relay.stop();
        relay = null;
        if (Build.VERSION.SDK_INT >= 29 && playback != null) playback.close();
        if (display != null) display.release();
        if (projection != null) projection.stop();
        if (reader != null) {
            new Handler(worker.getLooper()).post(reader::close);
            worker.quitSafely();
        }
        if (changed != null) changed.run();
        super.onDestroy();
    }
}
