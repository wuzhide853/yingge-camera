package studio.luma.camera;

import android.graphics.*;
import java.nio.ByteBuffer;
import java.util.List;

final class NightStack {
    static Bitmap merge(List<byte[]> exposures) throws Exception {
        Bitmap output=null;int[] base=null;int w=0,h=0,frames=0;
        for(byte[] jpeg:exposures){
            Bitmap frame=ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(jpeg)),(d,info,src)->{
                int width=info.getSize().getWidth(),height=info.getSize().getHeight();
                double scale=Math.min(1,Math.sqrt(2400000.0/((double)width*height)));
                d.setTargetSize(Math.max(1,(int)(width*scale)),Math.max(1,(int)(height*scale)));d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            });
            if(base==null){
                w=frame.getWidth();h=frame.getHeight();base=new int[w*h];frame.getPixels(base,0,w,0,0,w,h);frames++;frame.recycle();continue;
            }
            if(frame.getWidth()!=w||frame.getHeight()!=h){frame.recycle();continue;}
            int[] next=new int[w*h];frame.getPixels(next,0,w,0,0,w,h);frame.recycle();
            int dx=0,dy=0,best=Integer.MAX_VALUE;
            for(int yoff=-12;yoff<=12;yoff+=2)for(int xoff=-12;xoff<=12;xoff+=2){
                int error=Math.abs(xoff)+Math.abs(yoff);
                for(int y=16;y<h-16;y+=32)for(int x=16;x<w-16;x+=32)
                    error+=Math.abs(Coach.luma(base[y*w+x])-Coach.luma(next[(y+yoff)*w+x+xoff]));
                if(error<best){best=error;dx=xoff;dy=yoff;}
            }
            for(int y=Math.max(0,-dy);y<Math.min(h,h-dy);y++)for(int x=Math.max(0,-dx);x<Math.min(w,w-dx);x++){
                int i=y*w+x,p=base[i],q=next[i+dy*w+dx];
                if(Math.abs(Coach.luma(p)-Coach.luma(q))>24)continue;
                base[i]=Color.rgb((Color.red(p)*frames+Color.red(q))/(frames+1),(Color.green(p)*frames+Color.green(q))/(frames+1),(Color.blue(p)*frames+Color.blue(q))/(frames+1));
            }
            frames++;
        }
        if(base==null)throw new IllegalArgumentException();
        return Bitmap.createBitmap(base,w,h,Bitmap.Config.ARGB_8888);
    }
}
