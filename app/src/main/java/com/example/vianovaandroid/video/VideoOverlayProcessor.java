package com.example.vianovaandroid.video;

import android.graphics.Bitmap;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.vianovaandroid.detection.Detection;
import com.example.vianovaandroid.detection.DetectionOverlayDrawer;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;

/**
 * Post-process a raw survey MP4 to bake detection overlays into the video
 * stream, using {@link DetectionTimeline} to look up which boxes were
 * visible at each frame.
 *
 * <p>Pipeline (all running on a single worker thread):
 * <pre>
 *   MediaExtractor -> MediaCodec(decoder, AVC)
 *                       └-> OutputSurface (SurfaceTexture on OES texture)
 *                            └-> TextureRenderer (GLES2)
 *                                  + overlay bitmap (Canvas-drawn boxes)
 *                                  └-> InputSurface (encoder Surface)
 *                                        └-> MediaCodec(encoder, AVC)
 *                                              └-> MediaMuxer (output MP4)
 *   MediaExtractor -> [audio passthrough] -> MediaMuxer (output MP4)
 * </pre>
 *
 * <p>Output mp4 has the same width, height, frame rate, and presentation
 * timestamps as the input - we are NOT re-timestamping or re-scaling.
 * Audio (if present) is passed through without re-encoding so we don't
 * lose fidelity.
 *
 * <p>This class is single-shot - construct, call {@link #process()}, throw
 * away. No reuse.
 */
public class VideoOverlayProcessor {

    private static final String TAG = "VideoOverlayProcessor";

    /** Codec MIME we expect for the video track. */
    private static final String VIDEO_MIME_PREFIX = "video/";
    /** Mime for the muxed audio passthrough; whatever the input track reports. */
    private static final long DECODER_TIMEOUT_US = 10_000L;
    private static final long ENCODER_TIMEOUT_US = 10_000L;

    /** Default bitrate when the input format doesn't report one. ~8 Mbps. */
    private static final int FALLBACK_BITRATE = 8_000_000;
    /** Default I-frame interval if not in input. */
    private static final int IFRAME_INTERVAL = 1;
    /** Default frame rate if not in input. */
    private static final int FALLBACK_FRAME_RATE = 30;

    public interface ProgressCallback {
        /** Called periodically with completion percentage [0..100]. */
        void onProgress(int percent);
        /** Polled regularly; return true to abort processing cleanly. */
        boolean isCancelled();
    }

    public static final class Result {
        public final boolean success;
        @Nullable public final String error;
        @Nullable public final File outputFile;
        public final int framesProcessed;
        public final int framesWithOverlay;
        public final long elapsedMs;

        Result(boolean success, @Nullable String error, @Nullable File outputFile,
               int framesProcessed, int framesWithOverlay, long elapsedMs) {
            this.success = success;
            this.error = error;
            this.outputFile = outputFile;
            this.framesProcessed = framesProcessed;
            this.framesWithOverlay = framesWithOverlay;
            this.elapsedMs = elapsedMs;
        }

        static Result failure(@NonNull String msg, long elapsedMs) {
            return new Result(false, msg, null, 0, 0, elapsedMs);
        }
    }

    @NonNull private final File inputFile;
    @NonNull private final File outputFile;
    @NonNull private final DetectionTimeline timeline;
    private final long videoStartMs;
    private final boolean showConfidence;
    @Nullable private final ProgressCallback progress;

    public VideoOverlayProcessor(@NonNull File inputFile,
                                 @NonNull File outputFile,
                                 @NonNull DetectionTimeline timeline,
                                 long videoStartMs,
                                 boolean showConfidence,
                                 @Nullable ProgressCallback progress) {
        this.inputFile = inputFile;
        this.outputFile = outputFile;
        this.timeline = timeline;
        this.videoStartMs = videoStartMs;
        this.showConfidence = showConfidence;
        this.progress = progress;
    }

    @NonNull
    public Result process() {
        long start = System.currentTimeMillis();

        if (!inputFile.exists() || inputFile.length() == 0L) {
            return Result.failure("Input video missing or empty: "
                    + inputFile.getAbsolutePath(), 0L);
        }

        MediaExtractor videoExtractor = null;
        MediaExtractor audioExtractor = null;
        MediaCodec decoder = null;
        MediaCodec encoder = null;
        MediaMuxer muxer = null;
        EglCore eglCore = null;
        InputSurface inputSurface = null;
        OutputSurface outputSurface = null;
        TextureRenderer renderer = null;
        Bitmap overlayBitmap = null;
        int framesProcessed = 0;
        int framesWithOverlay = 0;

        try {
            // -------- 1. Open extractors for video and audio --------
            videoExtractor = new MediaExtractor();
            videoExtractor.setDataSource(inputFile.getAbsolutePath());

            int videoTrack = findTrack(videoExtractor, VIDEO_MIME_PREFIX);
            if (videoTrack < 0) {
                return Result.failure("No video track in input",
                        System.currentTimeMillis() - start);
            }
            videoExtractor.selectTrack(videoTrack);
            MediaFormat inputFormat = videoExtractor.getTrackFormat(videoTrack);

            int audioTrack = findTrack(videoExtractor, "audio/");
            MediaFormat audioFormat = null;
            if (audioTrack >= 0) {
                audioExtractor = new MediaExtractor();
                audioExtractor.setDataSource(inputFile.getAbsolutePath());
                audioExtractor.selectTrack(audioTrack);
                audioFormat = audioExtractor.getTrackFormat(audioTrack);
            }

            int width  = inputFormat.getInteger(MediaFormat.KEY_WIDTH);
            int height = inputFormat.getInteger(MediaFormat.KEY_HEIGHT);
            int bitrate = inputFormat.containsKey(MediaFormat.KEY_BIT_RATE)
                    ? inputFormat.getInteger(MediaFormat.KEY_BIT_RATE)
                    : FALLBACK_BITRATE;
            int frameRate = inputFormat.containsKey(MediaFormat.KEY_FRAME_RATE)
                    ? inputFormat.getInteger(MediaFormat.KEY_FRAME_RATE)
                    : FALLBACK_FRAME_RATE;

            long durationUs = inputFormat.containsKey(MediaFormat.KEY_DURATION)
                    ? inputFormat.getLong(MediaFormat.KEY_DURATION)
                    : 0L;

            Log.i(TAG, "Input video: " + width + "x" + height
                    + " @ " + frameRate + "fps, bitrate=" + bitrate
                    + ", duration=" + (durationUs / 1000L) + "ms"
                    + ", videoStartMs=" + videoStartMs
                    + ", detectionGroups=" + timeline.groupCount());

            // -------- 2. Build encoder + its input Surface --------
            MediaFormat outFormat = MediaFormat.createVideoFormat(
                    MediaFormat.MIMETYPE_VIDEO_AVC, width, height);
            outFormat.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            outFormat.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
            outFormat.setInteger(MediaFormat.KEY_FRAME_RATE, frameRate);
            outFormat.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, IFRAME_INTERVAL);
            // Request H.264 Main Profile so the output is playable on Windows Media Player
            // and other players that reject High Profile streams. AVCLevel41 supports up to
            // 1080p30, covering all typical survey video resolutions.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                outFormat.setInteger(MediaFormat.KEY_PROFILE,
                        MediaCodecInfo.CodecProfileLevel.AVCProfileMain);
                outFormat.setInteger(MediaFormat.KEY_LEVEL,
                        MediaCodecInfo.CodecProfileLevel.AVCLevel41);
            }

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
            encoder.configure(outFormat, null, null,
                    MediaCodec.CONFIGURE_FLAG_ENCODE);
            android.view.Surface encoderInput = encoder.createInputSurface();
            encoder.start();

            eglCore = new EglCore();
            inputSurface = new InputSurface(eglCore, encoderInput);
            inputSurface.makeCurrent();

            // -------- 3. Build the GL renderer (programs, textures) --------
            renderer = new TextureRenderer();
            renderer.initGl();

            // Pre-allocate the overlay bitmap once - we re-draw it in place.
            overlayBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);

            // -------- 4. Build decoder feeding an OES SurfaceTexture --------
            outputSurface = new OutputSurface(renderer);

            String inputMime = inputFormat.getString(MediaFormat.KEY_MIME);
            decoder = MediaCodec.createDecoderByType(inputMime);
            decoder.configure(inputFormat, outputSurface.getSurface(), null, 0);
            decoder.start();

            // -------- 5. Build muxer and assign tracks (video + optional audio) --------
            muxer = new MediaMuxer(outputFile.getAbsolutePath(),
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            // Match the input video's display rotation so playback orientation is preserved.
            if (inputFormat.containsKey(MediaFormat.KEY_ROTATION)) {
                muxer.setOrientationHint(inputFormat.getInteger(MediaFormat.KEY_ROTATION));
            }

            // -------- 6. Main decode/render/encode loop --------
            MediaCodec.BufferInfo decoderInfo = new MediaCodec.BufferInfo();
            MediaCodec.BufferInfo encoderInfo = new MediaCodec.BufferInfo();

            boolean inputDone = false;
            boolean decodeDone = false;
            boolean encodeDone = false;
            int videoTrackIdx = -1;
            boolean muxerStarted = false;

            // For overlay caching: if the same detection group applies to
            // multiple consecutive frames, we avoid re-rasterizing the bitmap.
            long lastOverlayGroupTs = Long.MIN_VALUE;
            float[] texMatrix = new float[16];
            int lastReportedPercent = -1;

            while (!encodeDone) {
                if (progress != null && progress.isCancelled()) {
                    Log.w(TAG, "Cancelled mid-process");
                    return Result.failure("Cancelled",
                            System.currentTimeMillis() - start);
                }

                // ---- 6a. Pump compressed samples into decoder ----
                if (!inputDone) {
                    int inIdx = decoder.dequeueInputBuffer(DECODER_TIMEOUT_US);
                    if (inIdx >= 0) {
                        ByteBuffer inBuf = decoder.getInputBuffer(inIdx);
                        if (inBuf == null) {
                            // Should not happen but defend against it.
                            inputDone = true;
                            decoder.queueInputBuffer(inIdx, 0, 0, 0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        } else {
                            int sampleSize = videoExtractor.readSampleData(inBuf, 0);
                            if (sampleSize < 0) {
                                inputDone = true;
                                decoder.queueInputBuffer(inIdx, 0, 0, 0,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            } else {
                                long pts = videoExtractor.getSampleTime();
                                decoder.queueInputBuffer(inIdx, 0, sampleSize, pts, 0);
                                videoExtractor.advance();
                            }
                        }
                    }
                }

                // ---- 6b. Drain decoded frames, render+encode ----
                if (!decodeDone) {
                    int outIdx = decoder.dequeueOutputBuffer(decoderInfo, DECODER_TIMEOUT_US);
                    if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        // Spin again, no action.
                    } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        // Expected on first frame; nothing for us to do.
                    } else if (outIdx >= 0) {
                        boolean eos = (decoderInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                        boolean render = !eos && decoderInfo.size > 0;
                        decoder.releaseOutputBuffer(outIdx, render);

                        if (render) {
                            if (!outputSurface.awaitNewImage()) {
                                Log.w(TAG, "SurfaceTexture frame timeout");
                                continue;
                            }
                            outputSurface.getTransformMatrix(texMatrix);

                            long frameTimeMs = videoStartMs + decoderInfo.presentationTimeUs / 1000L;
                            List<Detection> dets = timeline.detectionsAt(frameTimeMs);

                            // Look up which "group timestamp" this set came from.
                            // We re-rasterize only on group changes for efficiency.
                            long groupTs = dets.isEmpty() ? Long.MIN_VALUE
                                    : dets.get(0).timestamp;
                            if (groupTs != lastOverlayGroupTs) {
                                DetectionOverlayDrawer.drawOntoTransparent(
                                        overlayBitmap, dets, showConfidence);
                                renderer.uploadOverlayBitmap(overlayBitmap);
                                lastOverlayGroupTs = groupTs;
                            }

                            android.opengl.GLES20.glViewport(0, 0, width, height);
                            android.opengl.GLES20.glClearColor(0f, 0f, 0f, 1f);
                            android.opengl.GLES20.glClear(android.opengl.GLES20.GL_COLOR_BUFFER_BIT);

                            renderer.drawVideoFrame(texMatrix);
                            if (!dets.isEmpty()) {
                                renderer.drawOverlay();
                                framesWithOverlay++;
                            }

                            inputSurface.setPresentationTime(decoderInfo.presentationTimeUs * 1000L);
                            inputSurface.swapBuffers();
                            framesProcessed++;

                            // Progress as fraction of source duration.
                            if (progress != null && durationUs > 0) {
                                int pct = (int) ((decoderInfo.presentationTimeUs * 100L) / durationUs);
                                if (pct != lastReportedPercent) {
                                    lastReportedPercent = pct;
                                    progress.onProgress(pct);
                                }
                            }
                        }

                        if (eos) {
                            decodeDone = true;
                            encoder.signalEndOfInputStream();
                        }
                    }
                }

                // ---- 6c. Drain encoded samples to muxer ----
                while (true) {
                    int encIdx = encoder.dequeueOutputBuffer(encoderInfo, ENCODER_TIMEOUT_US);
                    if (encIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        break;
                    } else if (encIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (muxerStarted) {
                            throw new RuntimeException("encoder format changed twice");
                        }
                        MediaFormat newFormat = encoder.getOutputFormat();
                        videoTrackIdx = muxer.addTrack(newFormat);
                        // Add audio passthrough track now so muxer.start() sees both.
                        int audioTrackIdx = -1;
                        if (audioFormat != null) {
                            audioTrackIdx = muxer.addTrack(audioFormat);
                        }
                        muxer.start();
                        muxerStarted = true;
                        // Once started, write the entire audio track in one shot
                        // (avoids juggling two pipelines in the main loop).
                        if (audioFormat != null && audioExtractor != null && audioTrackIdx >= 0) {
                            copyAudio(audioExtractor, muxer, audioTrackIdx);
                        }
                    } else if (encIdx >= 0) {
                        ByteBuffer encBuf = encoder.getOutputBuffer(encIdx);
                        if (encBuf != null && encoderInfo.size > 0 && muxerStarted
                                && videoTrackIdx >= 0
                                && (encoderInfo.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            encBuf.position(encoderInfo.offset);
                            encBuf.limit(encoderInfo.offset + encoderInfo.size);
                            muxer.writeSampleData(videoTrackIdx, encBuf, encoderInfo);
                        }
                        boolean encEos = (encoderInfo.flags
                                & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                        encoder.releaseOutputBuffer(encIdx, false);
                        if (encEos) {
                            encodeDone = true;
                            break;
                        }
                    }
                }
            }

            if (progress != null) progress.onProgress(100);
            long elapsed = System.currentTimeMillis() - start;
            Log.i(TAG, "Overlay encode complete: frames=" + framesProcessed
                    + " withOverlay=" + framesWithOverlay
                    + " elapsedMs=" + elapsed
                    + " output=" + outputFile.getAbsolutePath()
                    + " size=" + outputFile.length() + "B");

            return new Result(true, null, outputFile,
                    framesProcessed, framesWithOverlay, elapsed);

        } catch (Throwable t) {
            Log.e(TAG, "process() failed", t);
            return Result.failure(t.getMessage() != null ? t.getMessage() : t.toString(),
                    System.currentTimeMillis() - start);

        } finally {
            // Tear down in reverse order; swallow per-resource exceptions.
            safeRecycle(overlayBitmap);
            safeRelease(renderer);
            safeRelease(outputSurface);
            safeRelease(inputSurface);
            safeRelease(eglCore);
            safeStop(decoder);
            safeStop(encoder);
            safeRelease(muxer);
            safeRelease(videoExtractor);
            safeRelease(audioExtractor);
        }
    }

    /**
     * Copy all samples from {@code audioExtractor}'s currently selected track
     * directly into the muxer's audio track without re-encoding. Audio in
     * surveys is short, mono, and AAC - bulk-copying is fast and bit-exact.
     */
    private static void copyAudio(@NonNull MediaExtractor audioExtractor,
                                  @NonNull MediaMuxer muxer,
                                  int audioTrackIdx) {
        ByteBuffer buf = ByteBuffer.allocate(256 * 1024);
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        audioExtractor.seekTo(0, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
        while (true) {
            int size = audioExtractor.readSampleData(buf, 0);
            if (size < 0) break;
            info.offset = 0;
            info.size = size;
            info.presentationTimeUs = audioExtractor.getSampleTime();
            int extractorFlags = audioExtractor.getSampleFlags();
            // MediaExtractor flag bits map 1:1 to MediaCodec.BUFFER_FLAG_*
            // for SYNC_SAMPLE; mask to known bits to avoid sneaking through
            // any flag the muxer doesn't understand.
            int muxFlags = 0;
            if ((extractorFlags & MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                muxFlags |= MediaCodec.BUFFER_FLAG_KEY_FRAME;
            }
            info.flags = muxFlags;
            muxer.writeSampleData(audioTrackIdx, buf, info);
            audioExtractor.advance();
        }
    }

    private static int findTrack(@NonNull MediaExtractor extractor,
                                 @NonNull String mimePrefix) {
        for (int i = 0; i < extractor.getTrackCount(); i++) {
            MediaFormat fmt = extractor.getTrackFormat(i);
            String mime = fmt.getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith(mimePrefix)) return i;
        }
        return -1;
    }

    // ==================== Defensive cleanup helpers ====================

    private static void safeRelease(@Nullable MediaExtractor x) {
        if (x != null) try { x.release(); } catch (Throwable ignored) {}
    }

    private static void safeStop(@Nullable MediaCodec c) {
        if (c == null) return;
        try { c.stop(); } catch (Throwable ignored) {}
        try { c.release(); } catch (Throwable ignored) {}
    }

    private static void safeRelease(@Nullable MediaMuxer m) {
        if (m == null) return;
        try { m.stop(); } catch (Throwable ignored) {}
        try { m.release(); } catch (Throwable ignored) {}
    }

    private static void safeRelease(@Nullable EglCore e) {
        if (e != null) try { e.release(); } catch (Throwable ignored) {}
    }

    private static void safeRelease(@Nullable InputSurface s) {
        if (s != null) try { s.release(); } catch (Throwable ignored) {}
    }

    private static void safeRelease(@Nullable OutputSurface s) {
        if (s != null) try { s.release(); } catch (Throwable ignored) {}
    }

    private static void safeRelease(@Nullable TextureRenderer r) {
        if (r != null) try { r.release(); } catch (Throwable ignored) {}
    }

    private static void safeRecycle(@Nullable Bitmap b) {
        if (b != null && !b.isRecycled()) {
            try { b.recycle(); } catch (Throwable ignored) {}
        }
    }
}
