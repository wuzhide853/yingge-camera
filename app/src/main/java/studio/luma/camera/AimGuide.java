package studio.luma.camera;

/** A single framing direction for one guidance session. Coordinates are preview-relative. */
final class AimGuide {
    enum Feedback { NONE, LOCK, ALIGNED }
    boolean active, aligned, lost, outside;
    float x, y;
    private float desiredX, desiredY, startX, startY, anchorX, anchorY;
    private float aspect, span, facing;
    private final float[] world = new float[3];
    private boolean hasReference;
    private long lastSample, lastDraw, insideSince;
    private int misses;
    private boolean lockAnnounced, alignmentArmed;
    private long awaySince;

    void start(float cx, float cy, float px, float py, float aspect, float span, boolean front, long now) {
        active = true;
        hasReference = aligned = lost = outside = false;
        lockAnnounced = false;
        alignmentArmed = true;
        awaySince = -1;
        misses = 0;
        insideSince = -1;
        lastSample = lastDraw = now;
        x = desiredX = startX = cx;
        y = desiredY = startY = cy;
        anchorX = px;
        anchorY = py;
        this.aspect = aspect;
        this.span = span;
        facing = front ? 1 : -1;
    }

    // R maps phone axes into world space. R-transpose maps the saved ray back
    // to the current view. Device Y is up, and the front preview is mirrored.
    void rotation(float[] r, long now) {
        if (!active || lost) return;
        lastSample = now;
        if (!hasReference) {
            float u = (startX - .5f) * span;
            float v = (.5f - startY) * span / aspect;
            for (int i = 0; i < 3; i++) {
                world[i] = r[3*i]*u + r[3*i+1]*v + r[3*i+2]*facing;
            }
            hasReference = true;
        }
        float depth = facing * project(r, 2);
        if (depth < .1f) {
            outside = true;
            return;
        }
        target(.5f + project(r, 0) / (depth * span),
               .5f - project(r, 1) * aspect / (depth * span));
    }

    private float project(float[] r, int axis) {
        return r[axis]*world[0] + r[axis+3]*world[1] + r[axis+6]*world[2];
    }

    // Image-only fallback. Reject sudden jumps to a different patch of texture.
    void track(float px, float py, long now) {
        float nx = startX + px - anchorX, ny = startY + py - anchorY;
        if (!active || lost) return;
        if (!Float.isFinite(nx) || !Float.isFinite(ny) || distance(nx-desiredX, ny-desiredY) > .10f) {
            lost = ++misses >= 3;
            return;
        }
        misses = 0;
        lastSample = now;
        hasReference = true;
        target(nx, ny);
    }

    private void target(float nx, float ny) {
        outside = nx < 0 || nx > 1 || ny < 0 || ny > 1;
        desiredX = Math.max(.04f, Math.min(.96f, nx));
        desiredY = Math.max(.04f, Math.min(.96f, ny));
    }

    private float distance(float dx, float dy) {
        return (float)Math.hypot(dx, dy / aspect);
    }

    boolean ready() { return hasReference && !outside && !lost; }

    Feedback advance(long now) {
        if (!active) return Feedback.NONE;
        float dt = Math.min(40, Math.max(0, now-lastDraw));
        lastDraw = now;
        if (now-lastSample > 2500) lost = true;
        float dx = desiredX-x, dy = desiredY-y;
        float delta = distance(dx, dy);
        if (!lost && delta > .003f) {
            float step = Math.min(dt / (80 + dt), dt * .0012f / delta);
            x += step * dx;
            y += step * dy;
        }
        float error = Math.max(distance(x-.5f, y-.5f), distance(desiredX-.5f, desiredY-.5f));
        if (!ready() || error > (aligned ? .050f : .035f)) {
            aligned = false;
            insideSince = -1;
        } else if (!aligned) {
            if (insideSince < 0) insideSince = now;
            aligned = now-insideSince >= 320;
        }
        // A short wobble out of alignment must not trigger another pulse.
        if (outside || error > .075f) {
            if (awaySince < 0) awaySince = now;
            if (now-awaySince >= 800) alignmentArmed = true;
        } else awaySince = -1;
        if (ready() && !lockAnnounced) {
            lockAnnounced = true;
            return Feedback.LOCK;
        }
        if (aligned && alignmentArmed) {
            alignmentArmed = false;
            return Feedback.ALIGNED;
        }
        return Feedback.NONE;
    }
}
