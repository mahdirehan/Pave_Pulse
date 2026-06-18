package com.example.vianovaandroid.video;

import android.graphics.SurfaceTexture;
import android.view.Surface;

import androidx.annotation.NonNull;

/**
 * Wraps a {@link SurfaceTexture} attached to a GL {@code OES} texture so the
 * MediaCodec video decoder can render into it. The texture is then read in
 * the GL shader and drawn onto whatever surface is currently bound (the
 * encoder input surface in our pipeline).
 *
 * <p>The decoder calls produce frames asynchronously; we use a frame-arrival
 * latch ({@link #awaitNewImage}) to block the render thread until a frame
 * is available, then call {@link SurfaceTexture#updateTexImage} on the
 * render thread (the only thread that has the GL context).
 *
 * <p>Threading model:
 * <ul>
 *   <li>The render thread creates this object and owns the GL context</li>
 *   <li>SurfaceTexture's {@code OnFrameAvailableListener} fires on its
 *       internal thread; we just signal the latch</li>
 * </ul>
 */
public class OutputSurface implements SurfaceTexture.OnFrameAvailableListener {

    private static final long FRAME_TIMEOUT_MS = 2500L;

    private final SurfaceTexture surfaceTexture;
    private final Surface surface;
    private final TextureRenderer renderer;
    private final Object frameLock = new Object();
    private boolean frameAvailable = false;

    public OutputSurface(@NonNull TextureRenderer renderer) {
        this.renderer = renderer;
        this.surfaceTexture = new SurfaceTexture(renderer.getVideoTextureId());
        this.surfaceTexture.setOnFrameAvailableListener(this);
        this.surface = new Surface(surfaceTexture);
    }

    /** Pass to {@code MediaCodec.configure(...)} as the decoder output surface. */
    @NonNull
    public Surface getSurface() {
        return surface;
    }

    /**
     * Block (with a timeout) until the decoder pushes the next frame to the
     * SurfaceTexture, then advance the texture image so the next
     * {@link TextureRenderer#drawVideoFrame} call samples it.
     *
     * @return true if a frame arrived, false if the timeout elapsed first
     */
    public boolean awaitNewImage() {
        synchronized (frameLock) {
            long deadline = System.currentTimeMillis() + FRAME_TIMEOUT_MS;
            while (!frameAvailable) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0) return false;
                try {
                    frameLock.wait(remaining);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            frameAvailable = false;
        }
        // updateTexImage MUST run on the GL thread (the thread that called
        // makeCurrent on this context). The render loop calls awaitNewImage
        // on that thread, so we're safe.
        surfaceTexture.updateTexImage();
        return true;
    }

    /** Fill the supplied 16-float array with the SurfaceTexture's transform. */
    public void getTransformMatrix(@NonNull float[] dst) {
        surfaceTexture.getTransformMatrix(dst);
    }

    @Override
    public void onFrameAvailable(@NonNull SurfaceTexture surfaceTexture) {
        synchronized (frameLock) {
            frameAvailable = true;
            frameLock.notifyAll();
        }
    }

    public void release() {
        surface.release();
        surfaceTexture.release();
    }
}
