package dev.castbridge;

import android.content.*;
import android.hardware.ConsumerIrManager;
import android.media.projection.MediaProjectionManager;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.mediarouter.app.MediaRouteButton;
import com.google.android.gms.cast.*;
import com.google.android.gms.cast.framework.*;
import com.google.android.gms.cast.framework.media.RemoteMediaClient;
import java.io.IOException;
import java.util.concurrent.*;

import static android.view.View.*;
import static dev.castbridge.Dashboard.*;

public class Main extends AppCompatActivity {
    Dashboard ui;
    private MediaRouteButton route;
    private CastContext cast;
    private final ExecutorService transmitter = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable update = new Runnable() {
        @Override public void run() {
            refresh();
            handler.postDelayed(this, 1500);
        }
    };

    @Override protected void attachBaseContext(Context base) {
        android.content.res.Configuration config = new android.content.res.Configuration(base.getResources().getConfiguration());
        config.setLocale(java.util.Locale.forLanguageTag("es-MX"));
        super.attachBaseContext(base.createConfigurationContext(config));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new Dashboard(this);
        setContentView(ui);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(ui, (view, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(
                androidx.core.view.WindowInsetsCompat.Type.systemBars() |
                androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        try {
            cast = CastContext.getSharedInstance(this);
            route = new MediaRouteButton(this);
            CastButtonFactory.setUpMediaRouteButton(this, route);
            // The labeled header button opens the standard chooser through this attached route.
            ui.addView(route, 0, 0);
        } catch (RuntimeException e) {
            cast = null;
            ui.connect.setVisibility(GONE);
        }
        remoteControls();
        if (state != null) ui.showRemote(state.getBoolean("remote"));
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 3);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("remote", ui.remoteTab.isSelected());
    }

    void connect() {
        if (cast == null || !route.performClick())
            message("No se encontró una TV con Google Cast. Revisa la red Wi-Fi o usa el enlace.");
    }

    void pick() {
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "image/jpeg","image/png","image/webp","video/mp4","video/webm"}), 1);
    }

    void screen() {
        if (Build.VERSION.SDK_INT < 29) {
            project(false);
            return;
        }
        new AlertDialog.Builder(this).setTitle("Compartir pantalla")
            .setMessage("El audio interno puede incluir otras apps. Android pide permiso de micrófono, pero solo se captura la reproducción permitida. Con audio hay unos segundos de retraso.")
            .setPositiveButton("Con audio", (dialog, which) -> {
                if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED)
                    project(true);
                else requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 4);
            })
            .setNegativeButton("Sin audio", (dialog, which) -> project(false))
            .setNeutralButton("Cancelar", null).show();
    }

    private void project(boolean audio) {
        startActivityForResult(getSystemService(MediaProjectionManager.class).createScreenCaptureIntent(), audio ? 5 : 2);
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == 4) {
            if (results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED)
                project(true);
            else message("Puedes compartir sin audio");
        }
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

    void copyLink() {
        if (Share.url == null) return;
        ClipData data = ClipData.newPlainText("CastBridge", Share.url);
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
        data.getDescription().setExtras(extras);
        getSystemService(ClipboardManager.class).setPrimaryClip(data);
        if (Build.VERSION.SDK_INT < 33) message("Enlace copiado");
    }

    private CastSession session() {
        CastSession current = cast == null ? null : cast.getSessionManager().getCurrentCastSession();
        return current != null && current.isConnected() ? current : null;
    }

    private RemoteMediaClient ownClient() {
        CastSession current = session();
        RemoteMediaClient client = current == null ? null : current.getRemoteMediaClient();
        if (Share.url == null || client == null || client.getMediaInfo() == null) return null;
        return Share.mediaUrl().equals(client.getMediaInfo().getContentId()) ? client : null;
    }

    void stopSharing() {
        stopService(new Intent(this, Share.class));
    }

    void sendFile() {
        if (Share.url == null || !Share.ready() || (Share.mirroring && !Share.live())) return;
        CastSession current = session();
        if (current == null || current.getRemoteMediaClient() == null) {
            connect();
            return;
        }
        MediaInfo info = new MediaInfo.Builder(Share.mediaUrl()).setContentType(Share.mime)
            .setStreamType(Share.live() ? MediaInfo.STREAM_TYPE_LIVE : MediaInfo.STREAM_TYPE_BUFFERED).build();
        CastOutput output = new CastOutput(cast.getSessionManager(), current, Share.mediaUrl());
        Share.output = output;
        current.getRemoteMediaClient().load(new MediaLoadRequestData.Builder().setMediaInfo(info).setAutoplay(true).build())
            .setResultCallback(result -> {
                if (Share.output != output) return;
                if (!result.getStatus().isSuccess()) message("Cast no pudo abrir el contenido. Revisa la red y el formato.");
                else message("Enviado. Abre Mando para controlar la TV.");
                refresh();
            });
    }

    void togglePlay() {
        RemoteMediaClient client = ownClient();
        if (client == null) return;
        (client.isPlaying() ? client.pause() : client.play()).setResultCallback(result -> {
            if (!result.getStatus().isSuccess()) message("La TV no cambió la reproducción");
            refresh();
        });
    }

    void skip(long delta) {
        RemoteMediaClient client = ownClient();
        if (client == null || Share.live() || client.getStreamDuration() <= 0) return;
        long target = Math.max(0, Math.min(client.getStreamDuration(), client.getApproximateStreamPosition() + delta));
        client.seek(target).setResultCallback(result -> {
            if (!result.getStatus().isSuccess()) message("No se pudo cambiar la posición");
        });
    }

    void volume(double delta) {
        CastSession current = session();
        if (current == null) return;
        try {
            if (delta == 0) current.setMute(!current.isMute());
            else if (Double.isFinite(current.getVolume()))
                current.setVolume(Math.max(0, Math.min(1, current.getVolume() + delta)));
            else message("La TV no informa el volumen");
        } catch (IOException | IllegalStateException e) {
            message("No se pudo ajustar el volumen de la TV");
        }
    }

    private void remoteControls() {
        LinearLayout panel = ui.panel(ui.remote);
        ui.text(panel, "Infrarrojos", 19, INK, true);
        ConsumerIrManager ir = getSystemService(ConsumerIrManager.class);
        if (ir == null || !ir.hasIrEmitter()) {
            ui.text(panel, "Este teléfono no tiene emisor infrarrojo. Los botones de canal y encendido requieren ese emisor.", 15, SLATE, false);
            return;
        }
        ConsumerIrManager.CarrierFrequencyRange[] ranges = ir.getCarrierFrequencies();
        if (ranges != null && java.util.Arrays.stream(ranges).noneMatch(
                r -> r.getMinFrequency() <= 38000 && r.getMaxFrequency() >= 38000)) {
            ui.text(panel, "El emisor no admite 38 kHz.", 15, SLATE, false);
            return;
        }
        ui.text(panel, "Elige la marca y apunta el teléfono a la TV.", 15, SLATE, false);
        Spinner profile = new Spinner(this);
        profile.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, Remote.values()));
        profile.setMinimumHeight(ui.dp(48));
        panel.addView(profile);
        TextView feedback = ui.text(panel, "", 14, SLATE, false);
        feedback.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        String[] labels = {"Encendido", "Volumen +", "Volumen −", "Silencio", "Canal +", "Canal −"};
        java.util.function.Function<Remote.Key, OnClickListener> press = key -> v -> {
            Remote selected = (Remote) profile.getSelectedItem();
            transmitter.execute(() -> {
                try {
                    ir.transmit(38000, selected.pattern(key));
                    runOnUiThread(() -> feedback.setText("Señal enviada · " + labels[key.ordinal()]));
                } catch (RuntimeException e) {
                    runOnUiThread(() -> feedback.setText("Error al emitir por infrarrojo"));
                }
            });
        };
        ui.pair(ui.row(panel, 8), labels[0], press.apply(Remote.Key.POWER), labels[3], press.apply(Remote.Key.MUTE));
        ui.pair(ui.row(panel, 8), labels[2], press.apply(Remote.Key.QUIETER), labels[1], press.apply(Remote.Key.LOUDER));
        ui.pair(ui.row(panel, 8), labels[5], press.apply(Remote.Key.PREVIOUS), labels[4], press.apply(Remote.Key.NEXT));
    }

    private void refresh() {
        boolean active = Share.url != null;
        boolean wifi;
        try { Share.wifiHost(this); wifi = true; }
        catch (IOException e) { wifi = false; }
        CastSession current = session();
        boolean connected = current != null;
        String device = connected && current.getCastDevice() != null ? current.getCastDevice().getFriendlyName() : "TV";
        boolean localOnly = active && Share.mirroring && !Share.live();
        boolean ready = Share.ready();
        RemoteMediaClient client = ownClient();
        boolean playing = client != null && (client.isPlaying() || client.isPaused() || client.isBuffering());
        if (active != (ui.session.getVisibility() == VISIBLE) && ui.home.isShown()) ui.scroll.scrollTo(0, 0);
        ui.wifiSettings.setVisibility(wifi ? GONE : VISIBLE);
        ui.stopRemote.setVisibility(active ? VISIBLE : GONE);
        ui.choices.setVisibility(active ? GONE : VISIBLE);
        ui.session.setVisibility(active ? VISIBLE : GONE);
        ui.network.setText(!wifi ? "Sin Wi-Fi" : connected ? "Cast · " + device : "Wi-Fi conectado");
        ui.heading.setText(!wifi ? (active ? "Se perdió la red" : "Conecta el teléfono") : !active ? "Lleva tu contenido a la TV" :
            !ready ? "Preparando audio…" : playing ? "En la TV" : Share.mirroring ? "Pantalla compartida" : "Archivo listo");
        ui.hint.setText(!wifi ? "Usa la misma red Wi-Fi que tu TV." : !active ?
            (connected ? "Elige qué enviar a " + device + "." : "Usa la misma red Wi-Fi en ambos dispositivos.") :
            localOnly ? "Sin audio, usa el enlace en la TV." : !ready ? "Espera unos segundos antes de enviar." :
            playing ? "Abre Mando para controlar la TV." : cast == null ? "Abre el enlace en la TV." :
            "Envía por Google Cast o usa el enlace de abajo.");
        if (active && !Share.url.contentEquals(ui.link.getText())) ui.link.setText(Share.url);
        if (!active) ui.link.setText("");
        ui.connect.setText(connected ? "Gestionar TV" : "Conectar TV");
        ui.send.setVisibility(cast != null && active && !localOnly && !playing ? VISIBLE : GONE);
        ui.send.setEnabled(ready);
        ui.send.setAlpha(ready ? 1 : .55f);
        ui.send.setText(!ready ? "Preparando transmisión…" : connected ? "Enviar a " + device : "Elegir TV con Google Cast");
        ui.volume.setVisibility(connected ? VISIBLE : GONE);
        ui.playback.setVisibility(playing && !Share.mime.startsWith("image/") ? VISIBLE : GONE);
        ui.play.setText(playing && client.isPlaying() ? "Pausar" : "Reproducir");
        ui.seek.setVisibility(playing && !Share.live() && client.getStreamDuration() > 0 ? VISIBLE : GONE);
        if (connected) {
            double volume = current.getVolume();
            ui.mute.setText(current.isMute() ? "Activar sonido" : "Silenciar");
            ui.receiver.setText(device + (current.isMute() ? " · Sin sonido" : Double.isFinite(volume) ?
                " · Volumen " + Math.round(volume * 100) + " %" : ""));
        } else ui.receiver.setText(cast == null ? "Google Cast no está disponible en este teléfono." :
            "Pulsa «Conectar TV» arriba para ajustar el volumen. Envía un video para controlar la reproducción.");
    }

    @Override protected void onStart() {
        super.onStart();
        Share.changed = this::refresh;
        update.run();
    }

    @Override protected void onStop() {
        handler.removeCallbacks(update);
        Share.changed = null;
        super.onStop();
    }

    @Override protected void onDestroy() {
        transmitter.shutdown();
        super.onDestroy();
    }

    private void message(String text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }
}
