package fyi.paisa.host;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.accessibility.AccessibilityNodeInfo;

public final class HostStatusBar extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bar = new RectF();
    private final Path clip = new Path();
    private final int barHeight;
    private int color = 0xFF777777;
    private int fromColor = color;
    private int toColor = color;
    private float transitionProgress = 1f;
    private boolean transitioning;
    private ValueAnimator animator;

    public HostStatusBar(Context context) {
        super(context);
        barHeight = Math.round(dp(context, 22));
        setContentDescription("Server status indicator");
    }

    public void setStatus(String label, int nextColor, boolean animate) {
        setContentDescription("Server status: " + label);
        if ((transitioning && nextColor == toColor) || (!transitioning && nextColor == color)) return;

        int startColor = transitioning ? blend(fromColor, toColor, transitionProgress) : color;
        if (animator != null) {
            ValueAnimator oldAnimator = animator;
            animator = null;
            oldAnimator.cancel();
        }
        transitioning = false;
        color = startColor;
        if (!animate) {
            color = nextColor;
            invalidate();
            return;
        }

        fromColor = startColor;
        toColor = nextColor;
        transitionProgress = 0f;
        transitioning = true;
        ValueAnimator nextAnimator = ValueAnimator.ofFloat(0f, 1f);
        animator = nextAnimator;
        nextAnimator.setDuration(520);
        nextAnimator.setInterpolator(new DecelerateInterpolator(1.3f));
        nextAnimator.addUpdateListener(value -> {
            transitionProgress = (Float) value.getAnimatedValue();
            invalidate();
        });
        nextAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animation) {
                if (animator != nextAnimator) return;
                animator = null;
                transitioning = false;
                color = nextColor;
                invalidate();
            }
        });
        nextAnimator.start();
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
        float width = getWidth();
        float height = getHeight();
        float radius = height / 2;
        bar.set(0, 0, width, height);
        paint.setShader(null);
        paint.setColor(transitioning ? fromColor : color);
        canvas.drawRoundRect(bar, radius, radius, paint);

        if (transitioning && width > 0) {
            float half = width * 0.5f * transitionProgress;
            float softEdge = Math.min(width * 0.075f * (1f - transitionProgress), half * 0.4f);
            float center = width * 0.5f;
            float left = center - half;
            float right = center + half;
            float[] stops = {
                    0f,
                    fraction(Math.max(0f, left - softEdge), width),
                    fraction(Math.min(width, left + softEdge), width),
                    fraction(Math.max(0f, right - softEdge), width),
                    fraction(Math.min(width, right + softEdge), width),
                    1f
            };

            clip.reset();
            clip.addRoundRect(bar, radius, radius, Path.Direction.CW);
            int save = canvas.save();
            canvas.clipPath(clip);
            paint.setShader(new LinearGradient(0, 0, width, 0,
                    new int[]{fromColor, fromColor, toColor, toColor, fromColor, fromColor},
                    stops, Shader.TileMode.CLAMP));
            canvas.drawRect(bar, paint);
            paint.setShader(null);
            canvas.restoreToCount(save);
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

    private static float fraction(float value, float maximum) {
        return Math.max(0f, Math.min(1f, value / maximum));
    }

    private static int blend(int start, int end, float fraction) {
        return (Integer) new ArgbEvaluator().evaluate(fraction, start, end);
    }
}
