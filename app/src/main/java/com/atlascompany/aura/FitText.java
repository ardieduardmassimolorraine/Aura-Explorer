package com.atlascompany.aura;

import android.content.Context;
import android.graphics.Paint;
import android.util.TypedValue;
import android.widget.TextView;

/** A one-line title that shrinks until every letter is there, whatever the screen or the font size. */
final class FitText extends TextView {
    private final float largest;

    FitText(Context c, float largestDp) {
        super(c);
        largest = Ui.dp(c, largestDp);
        setTextSize(TypedValue.COMPLEX_UNIT_PX, largest);
        setMaxLines(1);
        setHorizontallyScrolling(true);
        setIncludeFontPadding(false);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int room = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
        if (room > 0 && MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED) {
            Paint p = new Paint(getPaint());
            p.setTextSize(largest);
            float need = p.measureText(getText().toString());
            // A little to spare: letter spacing and rounding must never cut the last letter.
            float size = need > room * 0.94f ? largest * room * 0.94f / need : largest;
            if (Math.abs(size - getTextSize()) > 0.5f) setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    @Override protected void onTextChanged(CharSequence text, int start, int before, int count) {
        super.onTextChanged(text, start, before, count);
        requestLayout();
    }
}
