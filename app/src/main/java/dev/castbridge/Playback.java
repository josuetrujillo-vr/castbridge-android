package dev.castbridge;

import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.display.*;
import android.media.*;
import android.media.projection.MediaProjection;
import android.util.DisplayMetrics;
import android.view.Surface;
import androidx.annotation.RequiresApi;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;

@RequiresApi(29)
final class Playback {
    private MediaCodec video, audio;
    private Surface surface;
    private VirtualDisplay display;
    private AudioRecord record;
    private volatile boolean closed;
    private Thread thread;
    private byte[] config = new byte[0];
    private long origin, firstVideo = Long.MIN_VALUE;
    private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();

    void start(Context context, MediaProjection projection, LiveStream live, Runnable failed) throws Exception {
        if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            throw new SecurityException("Permiso de audio requerido");
        AudioPlaybackCaptureConfiguration capture = new AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build();
        record = new AudioRecord.Builder().setAudioPlaybackCaptureConfig(capture)
            .setAudioFormat(new AudioFormat.Builder().setSampleRate(48000)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build())
            .setBufferSizeInBytes(48000).build();
        MediaFormat sound = MediaFormat.createAudioFormat("audio/mp4a-latm", 48000, 2);
        sound.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        sound.setInteger(MediaFormat.KEY_BIT_RATE, 128000);
        audio = MediaCodec.createEncoderByType("audio/mp4a-latm");
        audio.configure(sound, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        audio.start();

        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        float scale = Math.min(1f, 1280f / Math.max(dm.widthPixels, dm.heightPixels));
        int w = (int)(dm.widthPixels * scale) / 16 * 16;
        int h = (int)(dm.heightPixels * scale) / 16 * 16;
        MediaFormat image = MediaFormat.createVideoFormat("video/avc", w, h);
        image.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        image.setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline);
        image.setInteger(MediaFormat.KEY_BIT_RATE, 2500000);
        image.setInteger(MediaFormat.KEY_FRAME_RATE, 24);
        image.setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, 24);
        image.setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 50000L);
        image.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
        video = MediaCodec.createEncoderByType("video/avc");
        video.configure(image, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        surface = video.createInputSurface();
        video.start();
        display = projection.createVirtualDisplay("CastBridge AV", w, h, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, surface, null, null);
        if (display == null) throw new IllegalStateException("Pantalla no disponible");
        record.startRecording();
        if (record.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING)
            throw new IllegalStateException("Captura de audio no disponible");
        origin = System.nanoTime() / 1000;
        thread = new Thread(() -> {
            try {
                encode(live);
            } catch (RuntimeException e) {
                if (!closed) failed.run();
            } finally {
                release();
            }
        }, "CastBridge-AV");
        thread.start();
    }

    private void encode(LiveStream live) {
        long samples = 0;
        while (!closed) {
            int index = audio.dequeueInputBuffer(5000);
            if (index >= 0) {
                ByteBuffer pcm = audio.getInputBuffer(index);
                int n = record.read(pcm, Math.min(4096, pcm.capacity()), AudioRecord.READ_BLOCKING);
                if (n <= 0) throw new IllegalStateException();
                audio.queueInputBuffer(index, 0, n, samples * 1000000L / 48000, 0);
                samples += n / 4;
            }
            drain(video, live);
            drain(audio, live);
        }
    }

    private void drain(MediaCodec codec, LiveStream live) {
        while (!closed) {
            int index = codec.dequeueOutputBuffer(info, 0);
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED && codec == video) {
                MediaFormat format = codec.getOutputFormat();
                ByteArrayOutputStream headers = new ByteArrayOutputStream();
                for (String key : new String[]{"csd-0", "csd-1"}) {
                    ByteBuffer csd = format.getByteBuffer(key);
                    if (csd != null) while (csd.hasRemaining()) headers.write(csd.get());
                }
                config = headers.toByteArray();
            }
            if (index < 0) return;
            if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                byte[] bytes = new byte[info.size];
                codec.getOutputBuffer(index).get(bytes);
                if (codec == video) {
                    // Some encoders start at zero, others use the system monotonic clock.
                    if (firstVideo == Long.MIN_VALUE)
                        firstVideo = Math.abs(info.presentationTimeUs - origin) < 2000000L
                            ? origin : info.presentationTimeUs;
                    long us = Math.max(0, info.presentationTimeUs - firstVideo);
                    live.video(us, (info.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0, config, bytes);
                } else live.audio(info.presentationTimeUs, bytes);
            }
            codec.releaseOutputBuffer(index, false);
        }
    }

    void close() {
        closed = true;
        if (thread == null) release();
    }

    private void release() {
        if (record != null) record.release();
        if (display != null) display.release();
        if (surface != null) surface.release();
        if (video != null) video.release();
        if (audio != null) audio.release();
    }
}
