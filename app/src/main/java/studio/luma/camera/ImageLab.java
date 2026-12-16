package studio.luma.camera;

import android.content.Context;
import android.graphics.*;
import java.io.*;
import java.lang.ref.WeakReference;
import java.nio.*;
import org.tensorflow.lite.Interpreter;
import org.wysaid.nativePort.CGENativeLibrary;

/** Source-space effects. Crop, orientation, existing look and watermark are applied afterwards. */
final class ImageLab {
    static final int MODE=32, AMOUNT=33;
    static final String[] NAMES={"关闭","人像留彩","人像背景虚化","肤色柔化","GPU · 冷调胶片","GPU · 高反差黑白"};
    private static final int SIDE=256;
    private final Context app;
    private Interpreter segmenter;
    private WeakReference<Bitmap> last=new WeakReference<>(null);
    private Bitmap cachedMask;
    private long previewMaskTime;
    private boolean previewReuse;
    private Bitmap previewMask;
    private ImageLab previewDetector;
    private java.util.concurrent.ExecutorService maskWorker;
    private boolean maskBusy,closed;
    ImageLab(Context context){app=context.getApplicationContext();}

    synchronized void close(){
        closed=true;
        if(maskWorker!=null)maskWorker.shutdownNow();
        if(previewDetector!=null)previewDetector.close();
        if(previewMask!=null){previewMask.recycle();previewMask=null;}
        if(segmenter!=null){segmenter.close();segmenter=null;}
        if(cachedMask!=null){cachedMask.recycle();cachedMask=null;}last.clear();
    }
    private void load() throws IOException {
        if(segmenter!=null)return;
        try(InputStream in=app.getAssets().open("portrait.tflite");ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
            byte[] chunk=new byte[65536];int n;
            while((n=in.read(chunk))!=-1)bytes.write(chunk,0,n);
            ByteBuffer model=direct(bytes.size());model.put(bytes.toByteArray()).rewind();
            segmenter=new Interpreter(model,new Interpreter.Options().setNumThreads(2));
        }
    }
    private static ByteBuffer direct(int size){return ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder());}
    // Red stores background probability and green the sum of skin probabilities.
    private Bitmap mask(Bitmap src)throws IOException{
        if(previewReuse&&previewMask!=null)return previewMask;
        if(last.get()==src&&cachedMask!=null)return cachedMask;
        load();Bitmap tiny=Bitmap.createScaledBitmap(src,SIDE,SIDE,true);
        int[] colors=new int[SIDE*SIDE];tiny.getPixels(colors,0,SIDE,0,0,SIDE,SIDE);if(tiny!=src)tiny.recycle();
        ByteBuffer input=direct(colors.length*12),output=direct(colors.length*24);
        for(int pixel:colors)for(int shift=16;shift>=0;shift-=8)input.putFloat((((pixel>>shift)&255)-127.5f)/127.5f);
        input.rewind();segmenter.run(input,output);output.rewind();
        float[] scores=new float[6];
        for(int i=0;i<colors.length;i++){
            float max=-Float.MAX_VALUE,min=Float.MAX_VALUE,sum=0;
            for(int j=0;j<6;j++){scores[j]=output.getFloat();max=Math.max(max,scores[j]);min=Math.min(min,scores[j]);sum+=scores[j];}
            if(min<0||Math.abs(sum-1)>.01f){
                sum=0;for(int j=0;j<6;j++){scores[j]=(float)Math.exp(scores[j]-max);sum+=scores[j];}
            }
            colors[i]=Color.rgb(Finish.clamp(scores[0]*255/sum),Finish.clamp((scores[2]+scores[3])*255/sum),0);
        }
        if(cachedMask!=null)cachedMask.recycle();
        cachedMask=Bitmap.createBitmap(colors,SIDE,SIDE,Bitmap.Config.ARGB_8888);last=new WeakReference<>(src);
        if(previewReuse)previewMaskTime=android.os.SystemClock.uptimeMillis();
        return cachedMask;
    }
    synchronized Bitmap preview(Bitmap src,int mode,int percent){
        if(closed)return src;
        if(mode>0&&mode<=3&&percent>0){
            if(maskWorker==null){maskWorker=java.util.concurrent.Executors.newSingleThreadExecutor();previewDetector=new ImageLab(app);}
            if(!maskBusy&&android.os.SystemClock.uptimeMillis()-previewMaskTime>=600){
                maskBusy=true;previewMaskTime=android.os.SystemClock.uptimeMillis();
                Bitmap sample=src.copy(Bitmap.Config.ARGB_8888,false);
                maskWorker.execute(()->{
                    Bitmap next=null;
                    try{
                        synchronized(previewDetector){next=previewDetector.mask(sample).copy(Bitmap.Config.ARGB_8888,false);}
                    }catch(IOException|RuntimeException ignored){}finally{sample.recycle();}
                    synchronized(ImageLab.this){
                        maskBusy=false;
                        if(closed){if(next!=null)next.recycle();return;}
                        if(next!=null){if(previewMask!=null)previewMask.recycle();previewMask=next;}
                    }
                });
            }
            if(previewMask==null)return src;
        }
        previewReuse=true;
        try{return effect(src,mode,percent);}finally{previewReuse=false;}
    }
    synchronized Bitmap effect(Bitmap src,int mode,int percent){
        if(mode<=0||mode>=NAMES.length||percent<=0)return src;
        float k=Math.min(1,percent/100f);
        if(mode>=4){
            String config=mode==4?"@adjust saturation 0.65 @curve R(0,0)(128,116)(255,248) B(0,12)(128,144)(255,255)":"@adjust saturation 0 @adjust contrast 1.4";
            Bitmap gpu=CGENativeLibrary.filterImage_MultipleEffects(src,config,k);
            if(gpu==null)throw new IllegalStateException("GPU 滤镜不可用");
            return gpu;
        }
        Bitmap labels;
        try{labels=mask(src);}catch(IOException e){throw new IllegalStateException("人像模型读取失败",e);}
        int w=src.getWidth(),h=src.getHeight();Bitmap result=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        Paint smooth=new Paint(Paint.FILTER_BITMAP_FLAG);
        Bitmap strip=Bitmap.createBitmap(w,1,Bitmap.Config.ARGB_8888);Canvas scan=new Canvas(strip);
        Bitmap blurred=null;
        if(mode!=1){int step=Math.max(2,Math.round(Math.min(w,h)*(mode==2?.026f:.009f)));
            blurred=Bitmap.createScaledBitmap(src,Math.max(1,w/step),Math.max(1,h/step),true);}
        int[] row=new int[w],weights=new int[w],soft=new int[w];
        for(int y=0;y<h;y++){
            src.getPixels(row,0,w,0,y,w,1);
            RectF dst=new RectF(0,-y,w,h-y);
            scan.drawBitmap(labels,null,dst,smooth);strip.getPixels(weights,0,w,0,0,w,1);
            if(blurred!=null){scan.drawBitmap(blurred,null,dst,smooth);strip.getPixels(soft,0,w,0,0,w,1);}
            for(int x=0;x<w;x++){
                int p=row[x],q=soft[x];
                if(mode==1){int lum=Coach.luma(p);q=Color.rgb(lum,lum,lum);}
                float a=k*(mode==3?Color.green(weights[x]):Color.red(weights[x]))/255;
                if(mode==3){float edge=Math.abs(Coach.luma(p)-Coach.luma(q));a*=.62f/(1+edge*.12f);}
                row[x]=Color.argb(Color.alpha(p),mix(Color.red(p),Color.red(q),a),mix(Color.green(p),Color.green(q),a),mix(Color.blue(p),Color.blue(q),a));
            }
            result.setPixels(row,0,w,0,y,w,1);
        }
        strip.recycle();if(blurred!=null&&blurred!=src)blurred.recycle();return result;
    }
    private static int mix(int a,int b,float k){return Math.round(a+(b-a)*k);}
    Bitmap print(Bitmap src,Look look,int strength,int[] a,int turns,boolean mirror,int aspect,int stamp,String signature,long time){
        return print(src,look,strength,a,turns,mirror,aspect,stamp,signature,time,null);
    }
    Bitmap print(Bitmap src,Look look,int strength,int[] a,int turns,boolean mirror,int aspect,int stamp,String signature,long time,RectF crop){
        Bitmap filtered=effect(src,a[MODE],a[AMOUNT]);
        try{return Print.render(filtered,look,strength,a,turns,mirror,aspect,stamp,signature,time,crop);}
        finally{if(filtered!=src)filtered.recycle();}
    }
}
