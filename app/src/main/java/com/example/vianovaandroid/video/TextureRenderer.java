package com.example.vianovaandroid.video;

import android.graphics.Bitmap;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.opengl.Matrix;
import android.util.Log;

import androidx.annotation.NonNull;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Two-pass GLES2 renderer used by the video overlay processor:
 * <ol>
 *   <li>Draw the decoded video frame (a {@code GL_TEXTURE_EXTERNAL_OES}
 *       texture from {@link android.graphics.SurfaceTexture}) onto the encoder
 *       input surface.</li>
 *   <li>Draw a translucent ARGB overlay bitmap (the rendered detection boxes
 *       + labels) on top, alpha-blended with the video.</li>
 * </ol>
 *
 * <p>Only the overlay texture changes per-frame; the video texture handle is
 * reused by SurfaceTexture across all frames.
 *
 * <p>The renderer is not thread-safe - all calls must run on the GL thread
 * (the thread that owns the current EGL context).
 */
public class TextureRenderer {

    private static final String TAG = "TextureRenderer";

    /** Full-screen quad: 2 triangles, position + texCoord interleaved. */
    private static final float[] QUAD = {
            // x,    y,    u,    v
            -1f, -1f,  0f, 0f,
             1f, -1f,  1f, 0f,
            -1f,  1f,  0f, 1f,
             1f,  1f,  1f, 1f,
    };
    private static final int FLOATS_PER_VERTEX = 4;
    private static final int VERTEX_STRIDE_BYTES = FLOATS_PER_VERTEX * 4;
    private static final int POSITION_OFFSET = 0;
    private static final int TEXCOORD_OFFSET = 2;

    private static final String VERTEX_SHADER =
            "uniform mat4 uMVPMatrix;\n" +
            "uniform mat4 uTexMatrix;\n" +
            "attribute vec4 aPosition;\n" +
            "attribute vec4 aTexCoord;\n" +
            "varying vec2 vTexCoord;\n" +
            "void main() {\n" +
            "    gl_Position = uMVPMatrix * aPosition;\n" +
            "    vTexCoord = (uTexMatrix * aTexCoord).xy;\n" +
            "}\n";

    /** Sampler is samplerExternalOES so we can read the camera SurfaceTexture. */
    private static final String FRAGMENT_SHADER_OES =
            "#extension GL_OES_EGL_image_external : require\n" +
            "precision mediump float;\n" +
            "varying vec2 vTexCoord;\n" +
            "uniform samplerExternalOES sTexture;\n" +
            "void main() {\n" +
            "    gl_FragColor = texture2D(sTexture, vTexCoord);\n" +
            "}\n";

    private static final String FRAGMENT_SHADER_2D =
            "precision mediump float;\n" +
            "varying vec2 vTexCoord;\n" +
            "uniform sampler2D sTexture;\n" +
            "void main() {\n" +
            "    gl_FragColor = texture2D(sTexture, vTexCoord);\n" +
            "}\n";

    private final FloatBuffer quadBuffer;
    private final float[] identity = new float[16];

    // Programs - one for OES (camera frame), one for 2D (overlay bitmap).
    private int oesProgram;
    private int oesAPosition;
    private int oesATexCoord;
    private int oesUMVPMatrix;
    private int oesUTexMatrix;
    private int oesUTexture;

    private int twoDProgram;
    private int twoDAPosition;
    private int twoDATexCoord;
    private int twoDUMVPMatrix;
    private int twoDUTexMatrix;
    private int twoDUTexture;

    /** OES texture id - feeds {@link android.graphics.SurfaceTexture}. */
    private int videoTextureId;
    /** 2D texture for the overlay bitmap - re-uploaded every N frames. */
    private int overlayTextureId;

    public TextureRenderer() {
        ByteBuffer bb = ByteBuffer.allocateDirect(QUAD.length * 4);
        bb.order(ByteOrder.nativeOrder());
        quadBuffer = bb.asFloatBuffer();
        quadBuffer.put(QUAD).position(0);
        Matrix.setIdentityM(identity, 0);
    }

    /** Compile shaders, allocate the OES + 2D texture objects. */
    public void initGl() {
        oesProgram = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER_OES);
        oesAPosition  = GLES20.glGetAttribLocation(oesProgram, "aPosition");
        oesATexCoord  = GLES20.glGetAttribLocation(oesProgram, "aTexCoord");
        oesUMVPMatrix = GLES20.glGetUniformLocation(oesProgram, "uMVPMatrix");
        oesUTexMatrix = GLES20.glGetUniformLocation(oesProgram, "uTexMatrix");
        oesUTexture   = GLES20.glGetUniformLocation(oesProgram, "sTexture");

        twoDProgram = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER_2D);
        twoDAPosition  = GLES20.glGetAttribLocation(twoDProgram, "aPosition");
        twoDATexCoord  = GLES20.glGetAttribLocation(twoDProgram, "aTexCoord");
        twoDUMVPMatrix = GLES20.glGetUniformLocation(twoDProgram, "uMVPMatrix");
        twoDUTexMatrix = GLES20.glGetUniformLocation(twoDProgram, "uTexMatrix");
        twoDUTexture   = GLES20.glGetUniformLocation(twoDProgram, "sTexture");

        int[] tex = new int[2];
        GLES20.glGenTextures(2, tex, 0);
        videoTextureId = tex[0];
        overlayTextureId = tex[1];

        // Configure OES (video) texture - clamp, bilinear, no mipmaps.
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTextureId);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

        // Configure 2D (overlay) texture.
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overlayTextureId);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
    }

    /** Texture name to attach to the decoder's output SurfaceTexture. */
    public int getVideoTextureId() {
        return videoTextureId;
    }

    /**
     * Upload {@code bitmap} as the overlay texture. The bitmap is expected to
     * be transparent except where detections are drawn; size matches the
     * encoder output dimensions.
     */
    public void uploadOverlayBitmap(@NonNull Bitmap bitmap) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overlayTextureId);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0);
    }

    /**
     * Draw the current SurfaceTexture contents to the bound EGL surface using
     * the provided transform (returned by
     * {@link android.graphics.SurfaceTexture#getTransformMatrix(float[])}).
     */
    public void drawVideoFrame(@NonNull float[] texMatrix) {
        GLES20.glUseProgram(oesProgram);
        GLES20.glUniformMatrix4fv(oesUMVPMatrix, 1, false, identity, 0);
        GLES20.glUniformMatrix4fv(oesUTexMatrix, 1, false, texMatrix, 0);

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTextureId);
        GLES20.glUniform1i(oesUTexture, 0);

        bindQuad(oesAPosition, oesATexCoord);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        disableQuad(oesAPosition, oesATexCoord);
    }

    /**
     * Draw the overlay texture on top, alpha-blended.
     *
     * <p>We flip the y coordinate via the texture matrix because Android
     * Bitmaps are top-left origin while GL textures use bottom-left.
     */
    public void drawOverlay() {
        GLES20.glUseProgram(twoDProgram);

        // Flip vertically: identity with y *= -1, y' = 1 - y.
        float[] flipY = new float[16];
        Matrix.setIdentityM(flipY, 0);
        Matrix.translateM(flipY, 0, 0f, 1f, 0f);
        Matrix.scaleM(flipY, 0, 1f, -1f, 1f);

        GLES20.glUniformMatrix4fv(twoDUMVPMatrix, 1, false, identity, 0);
        GLES20.glUniformMatrix4fv(twoDUTexMatrix, 1, false, flipY, 0);

        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overlayTextureId);
        GLES20.glUniform1i(twoDUTexture, 0);

        bindQuad(twoDAPosition, twoDATexCoord);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        disableQuad(twoDAPosition, twoDATexCoord);

        GLES20.glDisable(GLES20.GL_BLEND);
    }

    public void release() {
        if (oesProgram != 0) GLES20.glDeleteProgram(oesProgram);
        if (twoDProgram != 0) GLES20.glDeleteProgram(twoDProgram);
        int[] tex = { videoTextureId, overlayTextureId };
        GLES20.glDeleteTextures(2, tex, 0);
        oesProgram = 0;
        twoDProgram = 0;
        videoTextureId = 0;
        overlayTextureId = 0;
    }

    // ==================== helpers ====================

    private void bindQuad(int aPos, int aTex) {
        quadBuffer.position(POSITION_OFFSET);
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false,
                VERTEX_STRIDE_BYTES, quadBuffer);
        GLES20.glEnableVertexAttribArray(aPos);

        quadBuffer.position(TEXCOORD_OFFSET);
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false,
                VERTEX_STRIDE_BYTES, quadBuffer);
        GLES20.glEnableVertexAttribArray(aTex);
    }

    private void disableQuad(int aPos, int aTex) {
        GLES20.glDisableVertexAttribArray(aPos);
        GLES20.glDisableVertexAttribArray(aTex);
    }

    private static int buildProgram(@NonNull String vs, @NonNull String fs) {
        int v = compileShader(GLES20.GL_VERTEX_SHADER, vs);
        int f = compileShader(GLES20.GL_FRAGMENT_SHADER, fs);
        int program = GLES20.glCreateProgram();
        if (program == 0) throw new RuntimeException("glCreateProgram failed");
        GLES20.glAttachShader(program, v);
        GLES20.glAttachShader(program, f);
        GLES20.glLinkProgram(program);
        int[] linked = new int[1];
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0);
        if (linked[0] == 0) {
            String log = GLES20.glGetProgramInfoLog(program);
            GLES20.glDeleteProgram(program);
            throw new RuntimeException("Program link failed: " + log);
        }
        // Once linked we can drop the shader objects.
        GLES20.glDeleteShader(v);
        GLES20.glDeleteShader(f);
        return program;
    }

    private static int compileShader(int type, @NonNull String src) {
        int shader = GLES20.glCreateShader(type);
        if (shader == 0) throw new RuntimeException("glCreateShader failed");
        GLES20.glShaderSource(shader, src);
        GLES20.glCompileShader(shader);
        int[] status = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0);
        if (status[0] == 0) {
            String log = GLES20.glGetShaderInfoLog(shader);
            GLES20.glDeleteShader(shader);
            Log.e(TAG, "Shader compile failed: " + log);
            throw new RuntimeException("Shader compile failed: " + log);
        }
        return shader;
    }
}
