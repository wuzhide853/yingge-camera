package studio.luma.camera;

import android.graphics.*;

/** Run on Android with the app classes, via instrumentation. */
final class FrameReviewCheck {
    static void run() {
        Bitmap b=Bitmap.createBitmap(72,96,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(b);
        RectF subject=new RectF(.38f,.36f,.62f,.64f);
        Composition s=new Composition(subject,new RectF(.09f,.09f,.91f,.91f),0,1,"","人物");
        PointF center=new PointF(.5f,.5f);
        Composition.Direction dir=new Composition.Direction(center, center, "");
        Paint white=new Paint();
        white.setColor(Color.WHITE);
        for(int side:new int[]{0,1}){
            canvas.drawColor(Color.GRAY);
            canvas.drawRect(52*side,0,52*side+20,96,white);
            FrameReview r=new FrameReview(s,dir,b,2560f/4096);
            RectF crop=r.window(false,r.direction.aim.x,r.direction.aim.y);
            if(r.preferFull||!crop.contains(subject)||Math.round(4096*crop.width())<2560
                    ||(side==0?crop.centerX()<=.5f:crop.centerX()>=.5f))
                throw new AssertionError("Unsafe or wrong-side crop "+crop);
            if(!r.check(b,subject,crop,"").contains("减少")||
                    !r.check(b,subject,r.full,"").contains("仍明显"))
                throw new AssertionError("Review did not track the selected frame");
        }
        if(new FrameReview(s,dir,b,1).focused!=null)throw new AssertionError("Size floor");
        b.recycle();
    }
}
