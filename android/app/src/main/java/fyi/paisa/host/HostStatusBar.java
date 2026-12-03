package fyi.paisa.host;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

public final class HostStatusBar extends View {
    private static final int SEGMENTS = 7;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF segment = new RectF();
    private final float gap;
    private final int barHeight;
    private int color = 0xFF777777;
    private ValueAnimator animator;

    public HostStatusBar(Context context) {
        super(context);
        gap = dp(context, 5);
        barHeight = Math.round(dp(context, 11));
        setContentDescription("Server status indicator");
    }

    public void setStatus(String label, int nextColor, boolean animate) {
        setContentDescription("Server status: " + label);
        if (nextColor == color) return;
        if (animator != null) animator.cancel();
        if (!animate) {
            color = nextColor;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofObject(new ArgbEvaluator(), color, nextColor);
        animator.setDuration(240);
        animator.addUpdateListener(value -> {
            color = (Integer) value.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = resolveSize(barHeight, heightMeasureSpec);
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float totalGap = gap * (SEGMENTS - 1);
        float width = (getWidth() - totalGap) / SEGMENTS;
        float height = getHeight();
        float radius = height / 2;
        paint.setColor(color);
        for (int i = 0; i < SEGMENTS; i++) {
            float left = i * (width + gap);
            segment.set(left, 0, left + width, height);
            canvas.drawRoundRect(segment, radius, radius, paint);
        }
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.view.View");
        info.setText(getContentDescription());
    }

    private static float dp(Context context, int value) {
        return value * context.getResources().getDisplayMetrics().density;
    }
}
