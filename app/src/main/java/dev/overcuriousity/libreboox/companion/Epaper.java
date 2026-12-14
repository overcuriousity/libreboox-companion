package dev.overcuriousity.libreboox.companion;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Looks for an e-paper panel: black on white, thick outlines, large targets, no shadows or ripples. */
final class Epaper {
    private Epaper() {}

    static int dp(TextView view, int value) { return (int) (value * view.getResources().getDisplayMetrics().density); }

    /** Black text at the given size; bold for headings. */
    static void text(TextView view, int sp, boolean bold) {
        view.setTextColor(Color.BLACK);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        view.setTypeface(Typeface.SANS_SERIF, bold ? Typeface.BOLD : Typeface.NORMAL);
        view.setLineSpacing(0, 1.15f);
    }

    /** A full-width button, at least 64 dp tall: thick black outline, inverted while pressed, dashed when disabled. */
    static void button(Button button, int marginTopDp) {
        int stroke = dp(button, 3), radius = dp(button, 6);
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[] {android.R.attr.state_pressed}, shape(Color.BLACK, Color.BLACK, stroke, 0, radius));
        background.addState(new int[] {-android.R.attr.state_enabled}, shape(Color.WHITE, Color.BLACK, dp(button, 2), dp(button, 8), radius));
        background.addState(new int[] {}, shape(Color.WHITE, Color.BLACK, stroke, 0, radius));
        button.setBackground(background);
        button.setTextColor(new ColorStateList(
            new int[][] {{android.R.attr.state_pressed}, {}}, new int[] {Color.WHITE, Color.BLACK}));
        text(button, 20, true);
        button.setAllCaps(false);
        button.setStateListAnimator(null);
        button.setElevation(0);
        button.setMinHeight(dp(button, 64));
        button.setMinimumHeight(dp(button, 64));
        int padH = dp(button, 16), padV = dp(button, 12);
        button.setPadding(padH, padV, padH, padV);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(button, marginTopDp), 0, dp(button, 8));
        button.setLayoutParams(lp);
    }

    /** White panel with a thick black frame, for dialogs (no dimming behind them on e-paper). */
    static GradientDrawable frame(TextView anyView) {
        return shape(Color.WHITE, Color.BLACK, dp(anyView, 3), 0, dp(anyView, 6));
    }

    private static GradientDrawable shape(int fill, int line, int width, int dash, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radius);
        if (dash > 0) d.setStroke(width, line, dash, dash / 2f); else d.setStroke(width, line);
        return d;
    }
}
