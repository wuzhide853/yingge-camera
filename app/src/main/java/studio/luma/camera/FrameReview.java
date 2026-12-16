package studio.luma.camera;

import android.graphics.*;

/** Compare framing within the measured scene. All geometry is preview-relative. */
final class FrameReview {
    final RectF full = new RectF(0,0,1,1);
    final RectF focused;
    final Composition.Direction direction;
    final boolean preferFull;
    final String fullReason, focusReason;
    private final float initialBright, initialMargin;
    private final boolean measured;
    private final int threshold;

    FrameReview(Composition initial, Composition.Direction base, Bitmap sample, float floor) {
        RectF subject = initial.subject;
        measured = initial.detected;
        initialMargin = margin(full,subject);
        int w = sample.getWidth(), h = sample.getHeight();
        int sum = 0, count = 0;
        for (int y=0;y<h;y++) for (int x=0;x<w;x++) {
            if (!subject.contains((x+.5f)/w,(y+.5f)/h)) continue;
            sum += Coach.luma(sample.getPixel(x,y));
            count++;
        }
        threshold = Math.max(205,Math.min(248,sum/Math.max(1,count)+48));
        BrightAreas lights = new BrightAreas(sample,subject,threshold);
        initialBright = lights.share(full);
        float minSize = Math.max(floor,Math.max(subject.width(),subject.height())+.07f);
        float best = Float.MAX_VALUE;
        RectF choice = null;
        // Vary size and placement. A candidate must contain the complete measured box
        // and preserve a little breathing space on every side where it exists.
        for (float size : new float[]{minSize, initial.crop.width(), .82f, .92f}) {
            if (size<minSize || size>.95f) continue;
            float left = Math.max(0,Math.min(1,subject.right+.028f)-size);
            float right = Math.min(1-size,Math.max(0,subject.left-.028f));
            float top = Math.max(0,Math.min(1,subject.bottom+.028f)-size);
            float bottom = Math.min(1-size,Math.max(0,subject.top-.028f));
            if (left>right || top>bottom) continue;
            float x = Composition.clamp(base.aim.x-size/2,left,right);
            float y = Composition.clamp(base.aim.y-size/2,top,bottom);
            for (float u : new float[]{x,left,right,(x+left)/2,(x+right)/2}) {
                for (float v : new float[]{y,top,bottom,(y+top)/2,(y+bottom)/2}) {
                    RectF box = new RectF(u,v,u+size,v+size);
                    float score = 3*lights.share(box)+Math.abs(size-initial.crop.width())*.30f
                            +.40f*(Math.abs(u-x)+Math.abs(v-y));
                    if (score<best) { best=score; choice=box; }
                }
            }
        }
        focused = choice;
        boolean cleaner = choice!=null && improved(lights.share(choice));
        boolean small = subject.width()*subject.height()<.12f;
        preferFull = choice==null || (!cleaner && (!small || (measured && initialMargin<.02f)));
        fullReason = floor>=1 ? "保留原尺寸" : choice==null ? "保住主体边界" : "保留环境与边距";
        focusReason = cleaner ? "减少背景亮区" : "放大主体占比";
        if (cleaner) {
            PointF target=new PointF(choice.centerX(),choice.centerY());
            direction = new Composition.Direction(base.anchor,target,(measured?initial.subjectName:"所选区域")+" · 朝亮区较少的一侧取景");
        } else direction = base;
    }

    RectF window(boolean whole,float x,float y) {
        if (whole || focused==null) return full;
        return Composition.window(focused.centerX()+x-direction.aim.x,
                focused.centerY()+y-direction.aim.y,focused.width());
    }

    private boolean improved(float share) {
        return initialBright-share>=.025f && share<=initialBright*.65f;
    }

    private static float margin(RectF frame,RectF subject) {
        return Math.min(Math.min(subject.left-frame.left,frame.right-subject.right),
                Math.min(subject.top-frame.top,frame.bottom-subject.bottom))/frame.width();
    }

    String check(Bitmap sample,RectF subject,RectF frame,String advice) {
        float space=margin(frame,subject);
        if (space<-.005f) return "选框切到主体 · 改选全景或退一步";
        if (measured && space<.02f) return "主体仍贴边 · 想拍全可退一步";
        if (advice.contains("补光") || advice.contains("曝光")) return advice;
        float bright=new BrightAreas(sample,subject,threshold).share(frame);
        if (improved(bright))
            return measured?"背景亮区减少 · 主体在框内":"亮区减少 · 请核对所选区域边界";
        if (initialBright>.06f && bright>.06f) return "背景亮区仍明显 · 换个角度试试";
        if (measured && initialMargin<.025f && space>.05f) return "边距已增加 · 主体在框内";
        return advice;
    }

    /** Integral image of bright background pixels. Rectangle queries take constant time. */
    private static final class BrightAreas {
        final int w,h;
        final int[][] sums;
        BrightAreas(Bitmap sample,RectF subject,int threshold) {
            w=sample.getWidth(); h=sample.getHeight();
            sums=new int[h+1][w+1];
            for (int y=0;y<h;y++) {
                int row=0;
                for (int x=0;x<w;x++) {
                    if (!subject.contains((x+.5f)/w,(y+.5f)/h)
                            && Coach.luma(sample.getPixel(x,y))>=threshold) row++;
                    sums[y+1][x+1]=sums[y][x+1]+row;
                }
            }
        }
        float share(RectF box) {
            int l=Math.round(w*box.left), r=Math.round(w*box.right);
            int t=Math.round(h*box.top), b=Math.round(h*box.bottom);
            return (float)(sums[b][r]-sums[t][r]-sums[b][l]+sums[t][l])/((r-l)*(b-t));
        }
    }
}
