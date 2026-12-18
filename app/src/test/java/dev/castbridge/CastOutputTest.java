package dev.castbridge;

import com.google.android.gms.cast.MediaInfo;
import com.google.android.gms.cast.framework.CastSession;
import com.google.android.gms.cast.framework.SessionManager;
import com.google.android.gms.cast.framework.media.RemoteMediaClient;
import org.junit.*;
import static org.mockito.Mockito.*;

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = 34)
public class CastOutputTest {
    private final SessionManager manager = mock(SessionManager.class);
    private final CastSession session = mock(CastSession.class);
    private final RemoteMediaClient client = mock(RemoteMediaClient.class);
    private final CastOutput output = new CastOutput(manager, session, "our-stream");

    @Before public void connect() {
        when(manager.getCurrentCastSession()).thenReturn(session);
        when(session.getRemoteMediaClient()).thenReturn(client);
    }

    private void playing(String id) {
        MediaInfo info = mock(MediaInfo.class);
        when(info.getContentId()).thenReturn(id);
        when(client.getMediaInfo()).thenReturn(info);
    }

    @Test public void stopsReceiverAndEndsSession() {
        playing("our-stream");
        output.stop();
        verify(client).stop();
        verify(manager).endCurrentSession(true);
    }

    @Test public void notificationClosesReceiverWhenServiceStops() {
        var controller = org.robolectric.Robolectric.buildService(Share.class).create();
        Share.output = output;
        controller.get().onStartCommand(new android.content.Intent("stop"), 0, 1);
        org.junit.Assert.assertTrue(org.robolectric.Shadows.shadowOf(controller.get()).isStoppedBySelf());
        controller.destroy();
        verify(manager).endCurrentSession(true);
        org.junit.Assert.assertNull(Share.output);
    }

    @Test public void stopsDuringLoadWithoutMediaStatus() {
        output.stop();
        verify(manager).endCurrentSession(true);
    }

    @Test public void leavesOtherMediaAlone() {
        playing("other-stream");
        output.stop();
        verify(client, never()).stop();
        verify(manager, never()).endCurrentSession(anyBoolean());
    }

    @Test public void ignoresAnotherReceiver() {
        CastSession other = mock(CastSession.class);
        when(manager.getCurrentCastSession()).thenReturn(other);
        output.stop();
        verify(manager, never()).endCurrentSession(anyBoolean());
    }
}
