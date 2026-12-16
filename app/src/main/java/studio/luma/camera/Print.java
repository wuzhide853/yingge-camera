package studio.luma.camera;

import android.graphics.*;
import java.text.SimpleDateFormat;
import java.util.*;

final class Print {
    static final String[] RATIOS={"原比例","1∶1","4∶5","16∶9"};
    static final String[] STAMPS={"无水印","典藏白边","胶片日期","取景角标","旅行手记"};
    static Bitmap render(Bitmap source,Look look,int strength,int[] adjustment,int turns,boolean mirror,
                         int aspect,int stamp,String signature,long time,RectF crop){
        int sw=source.getWidth(),sh=source.getHeight();
        Rect region=new Rect(0,0,sw,sh);
        if(crop!=null){region.set(Math.round(crop.left*sw),Math.round(crop.top*sh),Math.round(crop.right*sw),Math.round(crop.bottom*sh));sw=region.width();sh=region.height();}
        int rw=turns%2==0?sw:sh,rh=turns%2==0?sh:sw;
        double ratio=aspect==0?(double)rw/rh:aspect==1?1:aspect==2?.8:16.0/9;
        int w=Math.max(1,Math.min(rw,(int)Math.round(rh*ratio)));
        int h=Math.max(1,Math.min(rh,(int)Math.round(rw/ratio)));
        float unit=Math.max(1,Math.min(w,h)/100f);
        int border=stamp==1?(int)(unit*2.2):0,foot=stamp==1?(int)(unit*11):0;
        Bitmap result=Bitmap.createBitmap(w+border*2,h+border+foot,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(result);
        c.drawColor(stamp==1?0xfff3f0e7:Color.BLACK);
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        p.setColorFilter(look.filter(strength,adjustment));
        c.save();c.clipRect(border,border,border+w,border+h);
        c.translate(border+w/2f,border+h/2f);if(mirror)c.scale(-1,1);
        c.rotate(turns*90);c.drawBitmap(source,region,new RectF(-sw/2f,-sh/2f,sw/2f,sh/2f),p);
        c.restore();p.setColorFilter(null);p.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        Finish.apply(result,border,border,w,h,adjustment,look.split,strength/100f);
        String date=time==0?"日期未知":new SimpleDateFormat("yyyy.MM.dd HH:mm",Locale.ROOT).format(new Date(time));
        String title=signature.trim().isEmpty()?"映格 LUMA":signature.trim();
        if(stamp==1){
            p.setColor(0xff252820);p.setTextSize(unit*4);
            fit(p,title,w*.60f);c.drawText(title,border+unit,border+h+unit*6.8f,p);
            p.setTextAlign(Paint.Align.RIGHT);p.setTextSize(unit*2.65f);
            c.drawText(date,border+w-unit,border+h+unit*6.6f,p);
        }else if(stamp==2){
            p.setTypeface(Typeface.MONOSPACE);p.setColor(0xffffa657);p.setShadowLayer(unit*.5f,0,0,Color.BLACK);
            p.setTextSize(unit*4.4f);p.setTextAlign(Paint.Align.RIGHT);
            c.drawText(date,w-unit*4,h-unit*4,p);
        }else if(stamp==4){
            p.setColor(0xcc181a19);c.drawRect(0,h-unit*14,w,h,p);p.setColor(Color.WHITE);
            String[] parts=signature.split("\\n",-1);
            p.setTextSize(unit*3.6f);String details=parts.length>1?parts[1]:"";fit(p,details,w-unit*6);
            c.drawText(details,unit*3,h-unit*8,p);p.setTextSize(unit*2.8f);
            String line=date+"  "+parts[0];fit(p,line,w-unit*6);c.drawText(line,unit*3,h-unit*3,p);
        }else if(stamp==3){
            p.setColor(0xdc161916);float y=h-unit*13;
            c.drawRoundRect(unit*3,y,Math.min(w-unit,unit*59),h-unit*3,unit,unit,p);
            p.setColor(0xffd6e8a3);p.setTextSize(unit*3.6f);fit(p,title,unit*42);
            c.drawCircle(unit*7,y+unit*5,unit,p);c.drawText(title,unit*10,y+unit*6.4f,p);
        }
        return result;
    }
    static void fit(Paint p,String text,float max){
        float width=p.measureText(text);if(width>max)p.setTextSize(p.getTextSize()*max/width);
    }
}
