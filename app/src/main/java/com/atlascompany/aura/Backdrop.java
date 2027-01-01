package com.atlascompany.aura;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/** The background of Carbon Red: a fine woven carbon with a red light coming from the top. */
final class Backdrop extends Drawable {
    private final int base;
    private final Paint weave = new Paint();
    private final Paint light = new Paint(Paint.ANTI_ALIAS_FLAG);

    Backdrop(int base, float density) {
        this.base = base;
        int side = Math.max(6, Math.round(6 * density));
        Bitmap tile = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        int thread = Ui.shade(base, 0.035f);
        for (int x = 0; x < side; x++) for (int y = 0; y < side; y++)
            tile.setPixel(x, y, (x + y) % side < side / 2 ? thread : base);
        weave.setShader(new BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
    }

    @Override protected void onBoundsChange(Rect b) {
        float radius = Math.max(1, b.width() * 0.85f);
        RadialGradient glow = new RadialGradient(0, 0, radius, new int[]{0x52FF2D46, 0x1CFF2D46, 0x00FF2D46},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
        Matrix place = new Matrix();
        place.setScale(1f, 0.62f);
        place.postTranslate(b.exactCenterX(), b.top);
        glow.setLocalMatrix(place);
        light.setShader(glow);
    }

    @Override public void draw(Canvas c) {
        c.drawRect(getBounds(), weave);
        c.drawRect(getBounds(), light);
    }

    @Override public void setAlpha(int alpha) { }
    @Override public void setColorFilter(ColorFilter filter) { }
    @Override public int getOpacity() { return PixelFormat.OPAQUE; }
}
