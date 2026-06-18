package com.example.vianovaandroid.video;

import android.opengl.EGLSurface;
import android.view.Surface;

import androidx.annotation.NonNull;

/**
 * Wrapper for the MediaCodec encoder's input {@link Surface}. Provides a GL
 * context that draws into this surface; calls {@link #setPresentationTime}
 * + {@link #swapBuffers} once per encoded frame.
 *
 * <p>Tied to a single {@link EglCore} for context lifecycle. Caller is
 * responsible for {@link #release}'ing this before disposing the encoder.
 */
public class InputSurface {

    private final EglCore eglCore;
    private final Surface surface;
    private EGLSurface eglSurface;

    public InputSurface(@NonNull EglCore eglCore, @NonNull Surface surface) {
        this.eglCore = eglCore;
        this.surface = surface;
        this.eglSurface = eglCore.createWindowSurface(surface);
    }

    /** Make this surface the current GL draw target. */
    public void makeCurrent() {
        eglCore.makeCurrent(eglSurface);
    }

    public void setPresentationTime(long nsecs) {
        eglCore.setPresentationTime(eglSurface, nsecs);
    }

    public boolean swapBuffers() {
        return eglCore.swapBuffers(eglSurface);
    }

    public void release() {
        if (eglSurface != null) {
            eglCore.releaseSurface(eglSurface);
            eglSurface = null;
        }
        surface.release();
    }
}
