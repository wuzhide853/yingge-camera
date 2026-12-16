package studio.luma.camera;

import android.content.Context;
import android.graphics.*;
import android.view.*;

final class ColorPad extends View {
    interface Listener { void changed(int warm,int tint); }
    final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    final Listener listener;
    int warm,tint;
    ColorPad(Context context,int warm,int tint,Listener listener){
        super(context);this.warm=warm;this.tint=tint;this.listener=listener;
        setContentDescription("调色盘，左冷右暖，上绿下洋红");setFocusable(true);
    }
    protected void onDraw(Canvas c){
        int w=getWidth(),h=getHeight();
        paint.setShader(new LinearGradient(0,0,w,0,0xff698eb2,0xffdfab77,Shader.TileMode.CLAMP));
        c.drawRoundRect(0,0,w,h,12,12,paint);
        paint.setShader(new LinearGradient(0,0,0,h,0x997ab799,0x99b865a5,Shader.TileMode.CLAMP));
        c.drawRoundRect(0,0,w,h,12,12,paint);paint.setShader(null);
        paint.setColor(0x99ffffff);
        for(int x=1;x<10;x++)for(int y=1;y<6;y++)c.drawCircle(w*x/10f,h*y/6f,2,paint);
        float px=Composition.clamp((warm+100)*w/200f,10,w-10),py=Composition.clamp((tint+100)*h/200f,10,h-10);
        paint.setColor(0xff252525);c.drawCircle(px,py,10,paint);paint.setColor(-1);c.drawCircle(px,py,7,paint);
    }
    public boolean onTouchEvent(MotionEvent e){
        if(e.getAction()==MotionEvent.ACTION_DOWN||e.getAction()==MotionEvent.ACTION_MOVE||e.getAction()==MotionEvent.ACTION_UP){
            warm=Math.round(Composition.clamp(e.getX()/getWidth(),0,1)*200)-100;
            tint=Math.round(Composition.clamp(e.getY()/getHeight(),0,1)*200)-100;
            listener.changed(warm,tint);invalidate();if(e.getAction()==MotionEvent.ACTION_UP)performClick();
        }return true;
    }
    public boolean performClick(){super.performClick();return true;}
}
