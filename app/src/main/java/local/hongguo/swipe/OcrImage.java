package local.hongguo.swipe;

import android.graphics.Bitmap;

final class OcrImage {
    /** Trim the arrow and rounded border from a positively located hint capsule. */
    static Bitmap text(Bitmap capsule) {
        int left = (int) (capsule.getHeight() * .9);
        int top = (int) (capsule.getHeight() * .18);
        return Bitmap.createBitmap(capsule, left, top,
                capsule.getWidth() - (int) (capsule.getHeight() * 1.1),
                capsule.getHeight() - (int) (capsule.getHeight() * .36));
    }
    static Bitmap binary(Bitmap input) {
        Bitmap result = input.copy(Bitmap.Config.ARGB_8888, true);
        int width = result.getWidth(), height = result.getHeight();
        int[] pixels = new int[width * height];
        result.getPixels(pixels, 0, width, 0, 0, width, height);
        for (int i = 0; i < pixels.length; i++) {
            int color = pixels[i];
            int min = Math.min((color >> 16) & 255, Math.min((color >> 8) & 255, color & 255));
            pixels[i] = min >= 220 ? 0xff000000 : 0xffffffff;
        }
        result.setPixels(pixels, 0, width, 0, 0, width, height);
        return result;
    }
}
