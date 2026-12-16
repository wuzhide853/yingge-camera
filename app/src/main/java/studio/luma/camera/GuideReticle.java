package studio.luma.camera;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.os.Build;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.View;

/** Preview overlay only. The cross stays at the optical center throughout both effects. */
final class GuideReticle {
    private static final int SHADOW = 0xc51a1932, MINT = 0xff80ffdb;
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path star = new Path();
    private final SweepGradient aurora = new SweepGradient(0, 0,
            new int[]{0xff80faff, 0xffa2acff, 0xffed9aff, 0xffffc8ae, 0xff80faff}, null);
    private final SweepGradient aligned = new SweepGradient(0, 0,
            new int[]{MINT, 0xffecffb5, MINT, 0xff7cefff, MINT}, null);
    private final float dp;
    private AimGuide.Feedback effect = AimGuide.Feedback.NONE;
    private long started;

    GuideReticle(float density) {
        dp = density;
        ink.setStrokeCap(Paint.Cap.ROUND);
        star.moveTo(0,-1);
        star.quadTo(.10f,-.12f,.78f,0);
        star.quadTo(.10f,.12f,0,1);
        star.quadTo(-.10f,.12f,-.78f,0);
        star.quadTo(-.10f,-.12f,0,-1);
        star.close();
    }

    void clear() { effect = AimGuide.Feedback.NONE; }

    void signal(View surface, AimGuide.Feedback event, long now) {
        if (event == AimGuide.Feedback.NONE || !surface.hasWindowFocus()) return;
        started = now;
        effect = ValueAnimator.areAnimatorsEnabled() ? event : AimGuide.Feedback.NONE;
        int touch = HapticFeedbackConstants.CLOCK_TICK;
        if (event == AimGuide.Feedback.ALIGNED) {
            touch = Build.VERSION.SDK_INT >= 30 ? HapticFeedbackConstants.CONFIRM
                                                : HapticFeedbackConstants.VIRTUAL_KEY;
        }
        surface.performHapticFeedback(touch);
    }

    private void stroke(int color, float thickness) {
        ink.setShader(null);
        ink.setStyle(Paint.Style.STROKE);
        ink.setColor(color);
        ink.setStrokeWidth(thickness * dp);
    }

    void draw(Canvas c, AimGuide aim, int w, int h, boolean verified) {
        float cx = w*.5f, cy = h*.5f;
        float gx = aim.x*w, gy = aim.y*h;
        float radius = .035f*w;
        if (!verified || !aim.ready() || (effect == AimGuide.Feedback.ALIGNED && !aim.aligned)) clear();
        if (!aim.lost) {
            if (verified && !aim.aligned) direction(c, cx, cy, gx, gy, radius);
            c.save();
            c.translate(gx, gy);
            ring(c, radius, verified && aim.aligned);
            c.restore();
        }
        for (int pass=0; pass<2; pass++) {
            stroke(pass==0 ? SHADOW : Color.WHITE, pass==0 ? 4 : 2);
            c.drawLine(cx-6*dp, cy, cx+6*dp, cy, ink);
            c.drawLine(cx, cy-6*dp, cx, cy+6*dp, ink);
        }
    }

    private void direction(Canvas c, float cx, float cy, float gx, float gy, float radius) {
        float gap = (float)Math.hypot(gx-cx, gy-cy) - radius;
        float opacity = Math.min(1, (gap/dp-20)/10);
        if (opacity <= 0) return;
        c.save();
        c.translate(cx, cy);
        c.rotate((float)Math.toDegrees(Math.atan2(gy-cy, gx-cx)));
        float tip = Math.min(34*dp, gap-5*dp);
        for (int pass=0; pass<2; pass++) {
            stroke(pass==0 ? SHADOW : 0xffadfaff, pass==0 ? 3.6f : 1.7f);
            ink.setAlpha(Math.round(ink.getAlpha()*opacity));
            c.drawLine(tip-4*dp,-3*dp,tip,0,ink);
            c.drawLine(tip-4*dp, 3*dp,tip,0,ink);
            for (float x=tip-8*dp; x>=10*dp; x-=6*dp) c.drawPoint(x,0,ink);
        }
        c.restore();
    }

    private void ring(Canvas c, float r, boolean locked) {
        long elapsed = SystemClock.uptimeMillis()-started;
        if (effect==AimGuide.Feedback.LOCK && elapsed<300) {
            float remaining = 1-elapsed/300f;
            c.rotate(-65*remaining*remaining);
        }
        SweepGradient tint = locked ? aligned : aurora;
        stroke(SHADOW, 4.6f);
        c.drawCircle(0,0,r,ink);
        stroke(Color.WHITE, 8);
        ink.setShader(tint);
        ink.setAlpha(55);
        c.drawCircle(0,0,r,ink);
        ink.setAlpha(255);
        ink.setStrokeWidth(2.6f*dp);
        if (locked) c.drawCircle(0,0,r,ink);
        else for (int i=0; i<4; i++) c.drawArc(-r,-r,r,r,90*i+10,70,false,ink);
        if (effect==AimGuide.Feedback.ALIGNED && elapsed<640) {
            float progress = elapsed/640f;
            float spread = 1-(1-progress)*(1-progress);
            ink.setAlpha(Math.round(220*(1-progress)));
            ink.setStrokeWidth((2.2f-1.4f*progress)*dp);
            c.drawCircle(0,0,r+spread*26*dp,ink);
            float sparkle = (float)Math.sin(Math.PI*progress);
            for (int i=0; i<4; i++) {
                c.save();
                c.rotate(45+i*90);
                c.translate(0,r+(5+spread*16)*dp);
                c.rotate(-45-i*90);
                float size = (i%2==0 ? 5 : 3)*dp*sparkle;
                c.scale(size,size);
                ink.setShader(null);
                ink.setColor(i%2==0 ? Color.WHITE : MINT);
                ink.setStyle(Paint.Style.FILL);
                c.drawPath(star,ink);
                c.restore();
            }
        }
    }
}
