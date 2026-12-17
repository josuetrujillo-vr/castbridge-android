package dev.castbridge;

import android.content.*;
import android.hardware.ConsumerIrManager;
import android.media.projection.MediaProjectionManager;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.mediarouter.app.MediaRouteButton;
import com.google.android.gms.cast.*;
import com.google.android.gms.cast.framework.*;
import com.google.android.gms.cast.framework.media.RemoteMediaClient;
import java.util.concurrent.*;

public class Main extends AppCompatActivity {
    private LinearLayout page;
    private TextView status;
    private Button file, screen, sound, stop, send;
    private CastContext cast;
    private final ExecutorService transmitter = Executors.newSingleThreadExecutor();

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * getResources().getDisplayMetrics().density);
        page.setPadding(pad, pad, pad, pad);
        scroll.addView(page);
        setContentView(scroll);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(scroll, (view, insets) -> {
            view.setPadding(0, insets.getSystemWindowInsetTop(), 0, insets.getSystemWindowInsetBottom());
            return insets;
        });
        label("CastBridge", 30);
        label("Usa una red Wi-Fi de confianza. Quien conozca el enlace podrá ver el contenido sin cifrar hasta que detengas la sesión.", 16);
        file = button("Elegir foto o video", v -> startActivityForResult(
            new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*","video/*"}), 1));
        if (Build.VERSION.SDK_INT >= 29) {
            label("El audio interno puede incluir otras apps. Android pide permiso de micrófono, pero solo capturamos reproducción permitida.", 15);
            sound = button("Pantalla con audio interno", v -> {
                if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED)
                    projectAudio();
                else requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 4);
            });
        } else label("El audio de pantalla requiere Android 10. Los videos conservan su sonido.", 15);
        screen = button("Compartir pantalla sin audio", v -> startActivityForResult(
            getSystemService(MediaProjectionManager.class).createScreenCaptureIntent(), 2));
        status = label("", 18);
        status.setTextIsSelectable(true);
        stop = button("Detener transmisión", v -> {
            RemoteMediaClient client = client();
            if (client != null && client.getMediaInfo() != null &&
                    Share.mediaUrl().equals(client.getMediaInfo().getContentId())) client.stop();
            stopService(new Intent(this, Share.class));
        });
        label("Google Cast", 23);
        try {
            cast = CastContext.getSharedInstance(this);
            MediaRouteButton route = new MediaRouteButton(this);
            CastButtonFactory.setUpMediaRouteButton(this, route);
            page.addView(route);
            label("Elige el receptor con el icono Cast y pulsa Enviar a Cast.", 15);
            send = button("Enviar a Cast", v -> sendFile());
            button("Pausa / reproducir", v -> {
                RemoteMediaClient client = client();
                if (client == null) message("Conecta un receptor Cast");
                else if (client.isPlaying()) client.pause();
                else client.play();
            });
        } catch (RuntimeException e) {
            label("Cast no disponible. Usa el enlace local.", 16);
        }
        remoteControls();
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 3);
    }

    private RemoteMediaClient client() {
        CastSession session = cast == null ? null : cast.getSessionManager().getCurrentCastSession();
        return session == null ? null : session.getRemoteMediaClient();
    }

    private void projectAudio() {
        startActivityForResult(getSystemService(MediaProjectionManager.class).createScreenCaptureIntent(), 5);
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == 4) {
            if (results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED)
                projectAudio();
            else message("Puedes compartir sin audio");
        }
    }

    private void sendFile() {
        RemoteMediaClient client = client();
        if (client == null) {
            message("Conecta un receptor Cast en esta red");
            return;
        }
        MediaInfo info = new MediaInfo.Builder(Share.mediaUrl()).setContentType(Share.mime)
            .setStreamType(Share.live() ? MediaInfo.STREAM_TYPE_LIVE : MediaInfo.STREAM_TYPE_BUFFERED).build();
        client.load(new MediaLoadRequestData.Builder().setMediaInfo(info).setAutoplay(true).build())
            .setResultCallback(result -> {
                if (!result.getStatus().isSuccess()) message("Cast no pudo abrir el archivo. Revisa la red y el formato.");
            });
    }

    private void remoteControls() {
        label("Control infrarrojo", 23);
        ConsumerIrManager ir = getSystemService(ConsumerIrManager.class);
        if (ir == null || !ir.hasIrEmitter()) {
            label("Sin emisor IR. Puedes controlar la reproducción por Cast.", 16);
            return;
        }
        ConsumerIrManager.CarrierFrequencyRange[] ranges = ir.getCarrierFrequencies();
        if (ranges != null && java.util.Arrays.stream(ranges).noneMatch(
                r -> r.getMinFrequency() <= 38000 && r.getMaxFrequency() >= 38000)) {
            label("El emisor no admite 38 kHz.", 16);
            return;
        }
        Spinner profile = new Spinner(this);
        profile.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, Remote.values()));
        page.addView(profile);
        String[] labels = {"Encendido", "Volumen +", "Volumen −", "Silencio", "Canal +", "Canal −"};
        for (Remote.Key key : Remote.Key.values()) button(labels[key.ordinal()], v -> {
            Remote selected = (Remote) profile.getSelectedItem();
            transmitter.execute(() -> {
                try {
                    ir.transmit(38000, selected.pattern(key));
                } catch (RuntimeException e) {
                    runOnUiThread(() -> message("Error al emitir por infrarrojo"));
                }
            });
        });
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null) return;
        Intent service = new Intent(this, Share.class);
        if (request == 1 && data.getData() != null) service.setData(data.getData());
        else if (request == 2 || request == 5) service.putExtra("grant", data).putExtra("audio", request == 5);
        else return;
        startForegroundService(service);
    }

    private void refresh() {
        boolean active = Share.url != null;
        file.setEnabled(!active);
        screen.setEnabled(!active);
        if (sound != null) sound.setEnabled(!active);
        stop.setEnabled(active);
        if (send != null) send.setEnabled(active && (!Share.mirroring || Share.live()));
        if (active && Share.live()) {
            status.setText("Espera 6 segundos y envía a Cast o usa Pantalla + audio en Roku\n" + Share.url);
            return;
        }
        status.setText(active ? "Abre en el navegador de la TV\n" + Share.url : "Sin transmisión");
    }

    @Override protected void onStart() {
        super.onStart();
        Share.changed = this::refresh;
        refresh();
    }

    @Override protected void onStop() {
        Share.changed = null;
        super.onStop();
    }

    @Override protected void onDestroy() {
        transmitter.shutdown();
        super.onDestroy();
    }

    private TextView label(String value, int size) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setPadding(0, 18, 0, 18);
        page.addView(text);
        return text;
    }

    private Button button(String value, View.OnClickListener click) {
        Button button = new Button(this);
        button.setText(value);
        button.setOnClickListener(click);
        page.addView(button);
        return button;
    }

    private void message(String text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }
}
