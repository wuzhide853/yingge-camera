package studio.luma.camera;

import android.graphics.*;
import java.util.ArrayList;

/** Score the same color transforms used by the camera on a small sample of the candidate. */
final class ToneReview {
    private static final ArrayList<Look> library = Look.library();
    final int[] looks = new int[3], strengths = {100,100,100};
    final String reason;

    ToneReview(Bitmap source,RectF region) {
        Bitmap input=Bitmap.createBitmap(30,40,Bitmap.Config.ARGB_8888);
        Bitmap output=Bitmap.createBitmap(30,40,Bitmap.Config.ARGB_8888);
        Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
        int w=source.getWidth(),h=source.getHeight();
        Rect area=new Rect(Math.round(region.left*w),Math.round(region.top*h),
                Math.round(region.right*w),Math.round(region.bottom*h));
        new Canvas(input).drawBitmap(source,area,new Rect(0,0,30,40),paint);
        Canvas canvas=new Canvas(output);
        int[] original=new int[1200],trial=new int[1200];
        input.getPixels(original,0,30,0,0,30,40);
        float mean=0;
        for(int p:original)mean+=Coach.luma(p);
        mean/=original.length;
        float baseline=cost(original,original);
        float first=Float.MAX_VALUE, second=Float.MAX_VALUE;
        for(int i=1;i<library.size();i++){
            Look look=library.get(i);
            float best=Float.MAX_VALUE;
            int power=0;
            for(int strength=30;strength<=90;strength+=30){
                paint.setColorFilter(look.filter(strength,look.recipe));
                canvas.drawBitmap(input,0,0,paint);
                output.getPixels(trial,0,30,0,0,30,40);
                float score=cost(original,trial);
                if(score<best){best=score;power=strength;}
            }
            if(best<first){
                second=first;looks[2]=looks[1];strengths[2]=strengths[1];
                first=best;looks[1]=i;strengths[1]=power;
            }else if(best<second){
                second=best;looks[2]=i;strengths[2]=power;
            }
        }
        input.recycle();output.recycle();
        if(first>=baseline-1.2f)reason="建议原色 · 调色收益小";
        else{
            String goal=mean<92?"适度提亮":mean>169?"压低亮度":"调整明暗反差";
            reason=library.get(looks[1]).name+" "+strengths[1]+"% · "+goal;
        }
    }

    private static float cost(int[] original,int[] trial){
        double sum=0,square=0,penalty=0;
        for(int i=0;i<trial.length;i++){
            int before=original[i], after=trial[i], lum=Coach.luma(after);
            sum+=lum;square+=lum*lum;
            int change=lum-Coach.luma(before);
            for(int shift=0;shift<=16;shift+=8){
                int a=(before>>shift)&255,b=(after>>shift)&255;
                // Penalize new channel clipping and color shifts beyond the luminance change.
                if((a>3&&b<=3)||(a<252&&b>=252))penalty+=90;
                penalty+=.16*Math.abs(b-a-change);
            }
        }
        double mean=sum/trial.length;
        double deviation=Math.sqrt(Math.max(0,square/trial.length-mean*mean));
        return (float)(penalty/trial.length + Math.max(0,92-mean)+Math.max(0,mean-169)
                +.45*Math.max(0,43-deviation)+.35*Math.max(0,deviation-72));
    }
}
