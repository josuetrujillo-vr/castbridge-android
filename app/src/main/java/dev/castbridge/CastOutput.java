package dev.castbridge;

import com.google.android.gms.cast.MediaInfo;
import com.google.android.gms.cast.framework.CastSession;
import com.google.android.gms.cast.framework.SessionManager;
import com.google.android.gms.cast.framework.media.RemoteMediaClient;

/** Lifetime of one load request, independent of the activity that started it. */
final class CastOutput {
    private final SessionManager manager;
    private final CastSession target;
    private final String url;

    CastOutput(SessionManager manager, CastSession target, String url) {
        this.manager = manager;
        this.target = target;
        this.url = url;
    }

    void stop() {
        CastSession current = manager.getCurrentCastSession();
        if (current == null) return;
        RemoteMediaClient client = current.getRemoteMediaClient();
        MediaInfo media = client == null ? null : client.getMediaInfo();
        // During loading the receiver may not have published a media status yet.
        if (media == null ? current != target : !url.equals(media.getContentId())) return;
        try {
            if (client != null) client.stop();
        } finally {
            manager.endCurrentSession(true);
        }
    }
}
