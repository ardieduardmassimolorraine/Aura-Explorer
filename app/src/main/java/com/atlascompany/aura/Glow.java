package com.atlascompany.aura;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/** The aura: a soft light in the color of the active panel, behind the top of the screen. */
final class Glow extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int color;
    private ValueAnimator animator;

    Glow(int color) { this.color = color; }

    void to(int target, boolean animate) {
        if (animator != null) animator.cancel();
        if (!animate) {
            color = target;
            invalidateSelf();
            return;
        }
        animator = ValueAnimator.ofObject(new ArgbEvaluator(), color, target);
        animator.setDuration(380);
        animator.addUpdateListener(a -> { color = (int) a.getAnimatedValue(); invalidateSelf(); });
        animator.start();
    }

    @Override public void draw(Canvas canvas) {
        int w = getBounds().width(), h = getBounds().height();
        canvas.drawColor(Ui.bg);
        light(canvas, w * 0.12f, 0, Math.max(w, h) * 0.46f, Ui.alpha(color, Ui.light ? 0x38 : 0x52));
        light(canvas, w * 1.02f, h * 0.06f, Math.max(w, h) * 0.34f, Ui.alpha(Ui.shade(color, 0.15f), Ui.light ? 0x22 : 0x2C));
    }

    private void light(Canvas canvas, float x, float y, float radius, int c) {
        if (radius <= 0) return;
        paint.setShader(new RadialGradient(x, y, radius, c, Ui.alpha(c, 0), Shader.TileMode.CLAMP));
        canvas.drawCircle(x, y, radius, paint);
    }

    @Override public void setAlpha(int alpha) { }
    @Override public void setColorFilter(ColorFilter filter) { }
    @Override public int getOpacity() { return PixelFormat.OPAQUE; }
}
