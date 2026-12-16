package studio.luma.camera;

import android.content.Context;
import android.graphics.*;
import org.tensorflow.lite.*;
import java.io.*;
import java.nio.*;

final class SceneGuide {
    private final Context context;
    private Interpreter model;
    private ByteBuffer input, output;
    private boolean unavailable;
    private final java.util.concurrent.atomic.AtomicReference<PointF> selection=new java.util.concurrent.atomic.AtomicReference<>();
    boolean matched;
    private int[] template;
    private int tx,ty,misses;
    volatile PointF tracked;
    SceneGuide(Context context){this.context=context.getApplicationContext();}
    void select(float x,float y){selection.set(new PointF(x,y));}
    void reset(){tracked=null;select(-1,-1);}
    String analyze(Bitmap frame){
        matched=false;
        String scene=classify(frame);
        PointF request=selection.getAndSet(null);
        if(request!=null){
            template=null;tracked=null;misses=0;
            if(request.x>=0){
                tx=clamp((int)(frame.getWidth()*request.x),14,frame.getWidth()-15);
                ty=clamp((int)(frame.getHeight()*request.y),14,frame.getHeight()-15);
                template=new int[49];int i=0;
                for(int dy=-12;dy<=12;dy+=4)for(int dx=-12;dx<=12;dx+=4)template[i++]=frame.getPixel(tx+dx,ty+dy);
            }
        }
        if(template!=null){
            int best=patchError(frame,tx,ty),bx=tx,by=ty;
            for(int dy=-39;dy<=39;dy+=3)for(int dx=-39;dx<=39;dx+=3){
                int x=tx+dx,y=ty+dy;
                if(x<12||y<12||x>=frame.getWidth()-12||y>=frame.getHeight()-12)continue;
                int err=patchError(frame,x,y)+2*(Math.abs(dx)+Math.abs(dy));
                if(err<best){best=err;bx=x;by=y;}
            }
            if(best>7200){
                if(++misses>=3){template=null;tracked=null;}return "主体暂时被遮挡";
            }
            misses=0;
            int sample=0;
            for(int dy=-12;dy<=12;dy+=4)for(int dx=-12;dx<=12;dx+=4){
                int old=template[sample],now=frame.getPixel(bx+dx,by+dy);
                template[sample++]=Color.rgb((Color.red(old)*3+Color.red(now))/4,(Color.green(old)*3+Color.green(now))/4,(Color.blue(old)*3+Color.blue(now))/4);
            }
            tx=bx;ty=by;
            float x=(float)tx/frame.getWidth(),y=(float)ty/frame.getHeight();
            tracked=new PointF(x,y);matched=true;float dx=x-(x<.5f?1f/3:2f/3),dy=y-(y<.5f?1f/3:2f/3);
            String tip=Math.max(Math.abs(dx),Math.abs(dy))<.055?"主体已靠近三分线交点":
                Math.abs(dx)>Math.abs(dy)?(dx>0?"镜头向右移一点":"镜头向左移一点"):(dy>0?"镜头向下移一点":"镜头抬高一点");
            return (scene.isEmpty()?"主体跟踪":scene)+" · "+tip;
        }
        if(scene.equals("美食"))return "美食 · 轻点主菜跟踪，给盘沿留一点空间";
        if(scene.equals("风景"))return "风景 · 试着让地平线贴近上方或下方三分线";
        return Coach.advise(frame);
    }
    private int patchError(Bitmap frame,int x,int y){
        int error=0,i=0;
        for(int dy=-12;dy<=12;dy+=4)for(int dx=-12;dx<=12;dx+=4){
            int p=frame.getPixel(x+dx,y+dy),q=template[i++];
            error+=Math.abs(Color.red(p)-Color.red(q))+Math.abs(Color.green(p)-Color.green(q))+Math.abs(Color.blue(p)-Color.blue(q));
        }
        return error;
    }
    private int clamp(int n,int lo,int hi){return Math.max(lo,Math.min(hi,n));}
    private String classify(Bitmap frame){
        if(unavailable)return "";
        try{
            if(model==null){
                try(InputStream in=context.getAssets().open("scene.tflite");ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
                    byte[] chunk=new byte[65536];int n;while((n=in.read(chunk))!=-1)bytes.write(chunk,0,n);
                    ByteBuffer data=direct(bytes.size());data.put(bytes.toByteArray()).rewind();
                    model=new Interpreter(data,new Interpreter.Options().setNumThreads(2));
                    input=direct(model.getInputTensor(0).numBytes());output=direct(model.getOutputTensor(0).numBytes());
                }
            }
            Tensor tin=model.getInputTensor(0),tout=model.getOutputTensor(0);
            int[] shape=tin.shape();Bitmap b=Bitmap.createScaledBitmap(frame,shape[2],shape[1],true);
            int[] pixels=new int[b.getWidth()*b.getHeight()];b.getPixels(pixels,0,b.getWidth(),0,0,b.getWidth(),b.getHeight());
            if(b!=frame)b.recycle();input.rewind();output.rewind();
            DataType type=tin.dataType();
            for(int p:pixels)for(int shift=16;shift>=0;shift-=8){
                int v=(p>>shift)&255;
                if(type==DataType.FLOAT32)input.putFloat((v-127.5f)/127.5f);
                else input.put((byte)(type==DataType.INT8?v-128:v));
            }
            input.rewind();model.run(input,output);output.rewind();
            float food=0,land=0,top=0;int label=-1;
            Tensor.QuantizationParams q=tout.quantizationParams();
            for(int i=0;i<tout.numElements();i++){
                float v=tout.dataType()==DataType.FLOAT32?output.getFloat():
                    ((tout.dataType()==DataType.INT8?output.get():output.get()&255)-q.getZeroPoint())*q.getScale();
                if(v>top){top=v;label=i;}
                if(i>=923&&i<=969&&i!=958)food+=v;
                if(i>=970&&i<=980&&i!=971)land+=v;
            }
            if(food>.38f&&label>=923&&label<=969&&label!=958)return "美食";
            if(land>.32f&&label>=970&&label<=980&&label!=971)return "风景";
        }catch(IOException|RuntimeException|LinkageError e){unavailable=true;android.util.Log.w("LumaVision","Scene model unavailable",e);}
        return "";
    }
    private ByteBuffer direct(int bytes){return ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());}
    void close(){if(model!=null)model.close();}
}
