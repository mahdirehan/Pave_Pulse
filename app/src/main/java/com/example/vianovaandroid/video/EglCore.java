package com.example.vianovaandroid.video;

import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.util.Log;
import android.view.Surface;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Minimal EGL 1.4 + recordable context helper.
 *
 * <p>Wraps the boilerplate needed to:
 * <ol>
 *   <li>Open an EGL display + GLES2 context</li>
 *   <li>Create a window surface from an arbitrary {@link Surface} (the
 *       MediaCodec encoder input Surface, in our case)</li>
 *   <li>Make the context current and present frames with {@code eglSwapBuffers}</li>
 * </ol>
 *
 * <p>The context is created with {@code EGL_RECORDABLE_ANDROID = TRUE} so the
 * encoder can capture frames straight from the GL pipeline without an
 * intermediate copy. This is the standard pattern from Android CTS
 * {@code DecodeEditEncodeTest}.
 *
 * <p>Not thread-safe - one EglCore per render thread.
 */
public class EglCore {

    private static final String TAG = "EglCore";

    /** From {@code EGL_RECORDABLE_ANDROID} extension (frameworks/native). */
    private static final int EGL_RECORDABLE_ANDROID = 0x3142;

    private EGLDisplay eglDisplay = EGL14.EGL_NO_DISPLAY;
    private EGLContext eglContext = EGL14.EGL_NO_CONTEXT;
    @Nullable private EGLConfig eglConfig;

    public EglCore() {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) {
            throw new RuntimeException("unable to get EGL14 display");
        }
        int[] version = new int[2];
        if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
            eglDisplay = EGL14.EGL_NO_DISPLAY;
            throw new RuntimeException("unable to initialize EGL14");
        }

        int[] attribs = {
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL_RECORDABLE_ANDROID, 1,
                EGL14.EGL_NONE
        };
        EGLConfig[] configs = new EGLConfig[1];
        int[] numConfigs = new int[1];
        if (!EGL14.eglChooseConfig(eglDisplay, attribs, 0, configs, 0,
                configs.length, numConfigs, 0)) {
            throw new RuntimeException("unable to find suitable EGLConfig");
        }
        eglConfig = configs[0];

        int[] ctxAttribs = { EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE };
        eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig,
                EGL14.EGL_NO_CONTEXT, ctxAttribs, 0);
        checkEglError("eglCreateContext");
        if (eglContext == EGL14.EGL_NO_CONTEXT) {
            throw new RuntimeException("null EGL context");
        }
    }

    /** Create a window surface wrapping the given Android Surface. */
    @NonNull
    public EGLSurface createWindowSurface(@NonNull Surface surface) {
        int[] attribs = { EGL14.EGL_NONE };
        EGLSurface eglSurface = EGL14.eglCreateWindowSurface(
                eglDisplay, eglConfig, surface, attribs, 0);
        checkEglError("eglCreateWindowSurface");
        if (eglSurface == null || eglSurface == EGL14.EGL_NO_SURFACE) {
            throw new RuntimeException("eglCreateWindowSurface failed");
        }
        return eglSurface;
    }

    /** Create a small offscreen pbuffer (used for the decoder->bitmap path). */
    @NonNull
    public EGLSurface createOffscreenSurface(int width, int height) {
        int[] attribs = {
                EGL14.EGL_WIDTH, width,
                EGL14.EGL_HEIGHT, height,
                EGL14.EGL_NONE
        };
        EGLSurface eglSurface = EGL14.eglCreatePbufferSurface(
                eglDisplay, eglConfig, attribs, 0);
        checkEglError("eglCreatePbufferSurface");
        if (eglSurface == null || eglSurface == EGL14.EGL_NO_SURFACE) {
            throw new RuntimeException("eglCreatePbufferSurface failed");
        }
        return eglSurface;
    }

    public void makeCurrent(@NonNull EGLSurface eglSurface) {
        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
            throw new RuntimeException("eglMakeCurrent failed");
        }
    }

    /** Push the current GL frame to the bound Surface. */
    public boolean swapBuffers(@NonNull EGLSurface eglSurface) {
        return EGL14.eglSwapBuffers(eglDisplay, eglSurface);
    }

    /**
     * Set the presentation timestamp on the next swapped frame. The encoder
     * reads this to drive the output mp4's frame timestamps. Caller passes
     * nanoseconds to match the MediaCodec convention.
     */
    public void setPresentationTime(@NonNull EGLSurface eglSurface, long nsecs) {
        EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, nsecs);
    }

    public void releaseSurface(@NonNull EGLSurface eglSurface) {
        EGL14.eglDestroySurface(eglDisplay, eglSurface);
    }

    public void release() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay,
                    EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            EGL14.eglDestroyContext(eglDisplay, eglContext);
            EGL14.eglReleaseThread();
            EGL14.eglTerminate(eglDisplay);
        }
        eglDisplay = EGL14.EGL_NO_DISPLAY;
        eglContext = EGL14.EGL_NO_CONTEXT;
        eglConfig = null;
    }

    private void checkEglError(@NonNull String op) {
        int error = EGL14.eglGetError();
        if (error != EGL14.EGL_SUCCESS) {
            String msg = op + ": EGL error 0x" + Integer.toHexString(error);
            Log.e(TAG, msg);
            throw new RuntimeException(msg);
        }
    }
}
