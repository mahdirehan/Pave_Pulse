package com.example.vianovaandroid.detection;

import android.graphics.Bitmap;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.YuvImage;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.camera.core.ImageProxy;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;

/**
 * Convert a CameraX {@link ImageProxy} (typically YUV_420_888) into a
 * rotated, RGB {@link Bitmap} suitable for {@link YoloDetector#detect}.
 *
 * <p>The conversion path is YUV_420_888 -> NV21 byte[] -> JPEG via
 * {@link YuvImage} -> {@link android.graphics.BitmapFactory#decodeByteArray}.
 * It's not the fastest possible (a custom JNI YUV->RGB would be faster), but
 * it is robust across all CameraX devices and avoids pulling in an extra
 * native dependency. Inference time dominates anyway.
 */
public final class ImageProxyConverter {

    private ImageProxyConverter() {}

    @Nullable
    public static Bitmap toBitmap(@NonNull ImageProxy image) {
        Bitmap bitmap;
        switch (image.getFormat()) {
            case ImageFormat.YUV_420_888:
                bitmap = yuvToRgb(image);
                break;
            case ImageFormat.JPEG: {
                ImageProxy.PlaneProxy plane = image.getPlanes()[0];
                ByteBuffer buf = plane.getBuffer();
                byte[] bytes = new byte[buf.remaining()];
                buf.get(bytes);
                bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                break;
            }
            default:
                return null;
        }
        if (bitmap == null) return null;

        // Apply the camera rotation so YOLO sees an upright frame.
        int rotation = image.getImageInfo().getRotationDegrees();
        if (rotation != 0) {
            Matrix m = new Matrix();
            m.postRotate(rotation);
            Bitmap rotated = Bitmap.createBitmap(bitmap, 0, 0,
                    bitmap.getWidth(), bitmap.getHeight(), m, true);
            if (rotated != bitmap) {
                bitmap.recycle();
            }
            bitmap = rotated;
        }
        return bitmap;
    }

    private static Bitmap yuvToRgb(@NonNull ImageProxy image) {
        ImageProxy.PlaneProxy[] planes = image.getPlanes();
        ByteBuffer yBuffer = planes[0].getBuffer();
        ByteBuffer uBuffer = planes[1].getBuffer();
        ByteBuffer vBuffer = planes[2].getBuffer();

        int ySize = yBuffer.remaining();
        int uSize = uBuffer.remaining();
        int vSize = vBuffer.remaining();

        // NV21 = Y plane followed by interleaved VU.
        byte[] nv21 = new byte[ySize + uSize + vSize];
        yBuffer.get(nv21, 0, ySize);
        vBuffer.get(nv21, ySize, vSize);
        uBuffer.get(nv21, ySize + vSize, uSize);

        YuvImage yuv = new YuvImage(nv21, ImageFormat.NV21,
                image.getWidth(), image.getHeight(), null);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        yuv.compressToJpeg(new Rect(0, 0, image.getWidth(), image.getHeight()), 85, baos);
        byte[] jpeg = baos.toByteArray();
        return android.graphics.BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
    }
}
