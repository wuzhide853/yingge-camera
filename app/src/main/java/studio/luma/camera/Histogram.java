package studio.luma.camera;

import android.graphics.*;
import android.view.View;
import android.content.Context;

final class Histogram extends View {
    private final int[] bins=new int[64];
    private int peak=1;
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    Histogram(Context ctx,Bitmap image){
        super(ctx);
        int step=Math.max(1,Math.min(image.getWidth(),image.getHeight())/250);
        for(int y=0;y<image.getHeight();y+=step)for(int x=0;x<image.getWidth();x+=step){
            int n=++bins[Coach.luma(image.getPixel(x,y))/4];peak=Math.max(peak,n);
        }
        setContentDescription("亮度直方图，左侧为暗部，右侧为亮部");
    }
    protected void onDraw(Canvas c){
        float width=getWidth()/64f;pen.setColor(Studio.LIME);
        for(int i=0;i<64;i++)c.drawRect(i*width,getHeight()*(1-bins[i]/(float)peak),(i+1)*width,getHeight(),pen);
    }
}
