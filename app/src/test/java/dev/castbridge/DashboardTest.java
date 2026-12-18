package dev.castbridge;

import android.content.Intent;
import android.graphics.*;
import android.view.View;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import com.google.android.gms.cast.framework.*;
import com.google.android.gms.cast.framework.media.RemoteMediaClient;
import com.google.android.gms.cast.MediaInfo;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w360dp-h760dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class DashboardTest {
    @Test public void sharingAndRemote() throws Exception {
        try (var controller = Robolectric.buildActivity(Main.class).setup()) {
            Main main = controller.get();
            Dashboard ui = main.ui;
            assertEquals(View.VISIBLE, ui.choices.getVisibility());
            assertEquals(View.GONE, ui.session.getVisibility());
            render(ui,"home");
            assertEquals(View.VISIBLE, ui.wifiSettings.getVisibility());
            var cm = main.getSystemService(android.net.ConnectivityManager.class);
            var network = cm.getActiveNetwork();
            var properties = mock(android.net.LinkProperties.class);
            var address = mock(android.net.LinkAddress.class);
            when(address.getAddress()).thenReturn(java.net.InetAddress.getByName("192.168.1.12"));
            when(properties.getLinkAddresses()).thenReturn(java.util.List.of(address));
            Shadows.shadowOf(cm).setLinkProperties(network, properties);
            var caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance();
            Shadows.shadowOf(caps).addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI);
            Shadows.shadowOf(cm).setNetworkCapabilities(network, caps);
            Share.changed.run();
            assertEquals(View.GONE, ui.wifiSettings.getVisibility());
            render(ui, "wifi");
            ui.remoteTab.performClick();
            assertTrue(ui.remoteTab.isSelected());
            assertEquals(View.GONE, ui.home.getVisibility());
            assertEquals(View.GONE, ui.volume.getVisibility());
            render(ui,"remote");
            ui.transmitTab.performClick();
            ui.choices.getChildAt(1).performClick();
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, Shadows.shadowOf(main).getNextStartedActivity().getAction());
            Share.url = "http://192.168.1.12:8090/123456789123";
            Share.mime = "video/mp4";
            Share.changed.run();
            assertEquals(View.GONE, ui.choices.getVisibility());
            assertEquals(Share.url, ui.link.getText().toString());
            var cast = mock(CastContext.class);
            var manager = mock(SessionManager.class);
            var session = mock(CastSession.class);
            var client = mock(RemoteMediaClient.class, RETURNS_DEEP_STUBS);
            var info = mock(MediaInfo.class);
            when(cast.getSessionManager()).thenReturn(manager);
            when(manager.getCurrentCastSession()).thenReturn(session);
            when(session.isConnected()).thenReturn(true);
            when(session.getRemoteMediaClient()).thenReturn(client);
            when(session.getVolume()).thenReturn(.5);
            when(client.getMediaInfo()).thenReturn(info);
            when(info.getContentId()).thenReturn("unrelated");
            when(client.isPlaying()).thenReturn(true);
            when(client.getStreamDuration()).thenReturn(60000L);
            when(client.getApproximateStreamPosition()).thenReturn(55000L);
            org.robolectric.util.ReflectionHelpers.setField(main, "cast", cast);
            ui.connect.setVisibility(View.VISIBLE);
            Share.changed.run();
            render(ui,"active");
            assertEquals(View.GONE, ui.playback.getVisibility());
            main.togglePlay();
            verify(client, never()).pause();
            when(info.getContentId()).thenReturn(Share.mediaUrl());
            Share.changed.run();
            ui.remoteTab.performClick();
            render(ui, "controls");
            assertEquals(View.VISIBLE, ui.playback.getVisibility());
            ui.play.performClick();
            verify(client).pause();
            when(client.isPlaying()).thenReturn(false);
            when(client.isPaused()).thenReturn(true);
            Share.changed.run();
            ui.play.performClick();
            verify(client).play();
            ui.seek.getChildAt(1).performClick();
            verify(client).seek(60000L);
            ui.mute.performClick();
            verify(session).setMute(true);
            main.volume(.05);
            verify(session).setVolume(.55);
            ui.transmitTab.performClick();
            assertEquals(View.VISIBLE, ui.stopRemote.getVisibility());
            ui.stop.performClick();
            assertEquals(Share.class.getName(), Shadows.shadowOf(main.getApplication())
                .getNextStoppedService().getComponent().getClassName());
            Share.mirroring = true;
            Share.mime = "image/jpeg";
            Share.changed.run();
            assertEquals(View.GONE, ui.send.getVisibility());
            Share.mime = LiveStream.MIME;
            Share.changed.run();
            assertFalse(ui.send.isEnabled());
            Share.url = null;
            Share.mime = null;
            Share.mirroring = false;
            Share.changed.run();
            assertEquals("", ui.link.getText().toString());
            assertEquals(View.VISIBLE, ui.choices.getVisibility());
            ui.choices.getChildAt(2).performClick();
            assertTrue(org.robolectric.shadows.ShadowDialog.getLatestDialog().isShowing());
        }
    }
    private void render(View view, String name) throws Exception {
        view.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(740, View.MeasureSpec.EXACTLY));
        view.layout(0,0,360,740);
        Bitmap bitmap = Bitmap.createBitmap(360,740, Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(bitmap));
        try (var output = new java.io.FileOutputStream("build/" + name + ".png")) {
            bitmap.compress(Bitmap.CompressFormat.PNG,100,output);
        }
    }
}
