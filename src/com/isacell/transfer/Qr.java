package com.isacell.transfer;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.hardware.Camera;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import com.google.zxing.*;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.google.zxing.qrcode.QRCodeWriter;

/** Dibuja y lee códigos QR. */
@SuppressWarnings("deprecation")
final class Qr {
    static Bitmap draw(String text, int size) throws WriterException {
        BitMatrix m = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size);
        int[] px = new int[size * size];
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) px[y * size + x] = m.get(x, y) ? Color.BLACK : Color.WHITE;
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888);
    }

    interface Found { void code(String text); }

    static final class Reader extends SurfaceView implements SurfaceHolder.Callback, Camera.PreviewCallback {
        private Camera camera;
        private final Found found;
        private boolean done;
        private long last;

        Reader(Activity a, Found found) {
            super(a);
            this.found = found;
            getHolder().addCallback(this);
        }

        @Override public void surfaceCreated(SurfaceHolder h) {
            try {
                camera = Camera.open();
                if (camera == null) return;
                Camera.Parameters p = camera.getParameters();
                Camera.Size best = p.getPreviewSize();
                int bestArea = 0;
                for (Camera.Size s : p.getSupportedPreviewSizes())
                    if (s.width <= 1600 && s.width * 3 == s.height * 4 && s.width * s.height > bestArea) {
                        best = s; bestArea = s.width * s.height;
                    }
                p.setPreviewSize(best.width, best.height);
                if (p.getSupportedFocusModes().contains("continuous-picture")) p.setFocusMode("continuous-picture");
                camera.setParameters(p);
                camera.setDisplayOrientation(90);
                camera.setPreviewDisplay(h);
                camera.setPreviewCallback(this);
                camera.startPreview();
            } catch (Exception e) { release(); }
        }

        @Override public void onPreviewFrame(byte[] data, Camera c) {
            long now = System.currentTimeMillis();
            if (done || now - last < 250) return;
            last = now;
            Camera.Size s = c.getParameters().getPreviewSize();
            try {
                Result r = new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(
                        new PlanarYUVLuminanceSource(data, s.width, s.height, 0, 0, s.width, s.height, false))));
                done = true;
                found.code(r.getText());
            } catch (ReaderException e) { /* todavía no se ve */ }
        }

        void release() {
            if (camera != null) {
                camera.setPreviewCallback(null);
                camera.stopPreview();
                camera.release();
                camera = null;
            }
        }

        @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int he) { }
        @Override public void surfaceDestroyed(SurfaceHolder h) { release(); }
    }
}
