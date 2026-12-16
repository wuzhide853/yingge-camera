package studio.luma.camera;

import android.content.Context;
import android.graphics.*;
import java.io.*;
import java.nio.*;
import java.util.*;
import org.tensorflow.lite.Interpreter;

/** All rectangles use the unzoomed preview's normalized coordinate space. */
final class Composition {
    final RectF subject,crop;
    final int first,second;
    final String reason, subjectName;
    final boolean detected;
    Composition(RectF subject,RectF crop,int first,int second,String reason,String subjectName){
        this.subject=subject;this.crop=crop;this.first=first;this.second=second;this.reason=reason;
        this.subjectName=subjectName;this.detected=subjectName!=null;
    }
    static float clamp(float n,float lo,float hi){return Math.max(lo,Math.min(hi,n));}
    static RectF window(float x,float y,float extent){
        float left=clamp(x-extent/2,0,1-extent),top=clamp(y-extent/2,0,1-extent);
        return new RectF(left,top,left+extent,top+extent);
    }
    static RectF oriented(RectF area,int rotation,boolean front){
        if(area==null)return null;
        RectF r=new RectF(area);
        if(front){r.set(1-area.right,area.top,1-area.left,area.bottom);rotation=(360-rotation)%360;}
        for(int i=0;i<rotation/90;i++)r.set(1-r.bottom,r.left,1-r.top,r.right);
        return r;
    }
    static final class Direction {
        final PointF anchor, aim;
        final String explanation;
        Direction(PointF anchor,PointF aim,String explanation){
            this.anchor=anchor;this.aim=aim;this.explanation=explanation;
        }
    }

    // Camera rotation can reveal space beyond the current view. Unlike a crop,
    // its target must not be clamped by the size of the exported rectangle.
    Direction direction(Bitmap thumbnail,PointF selected,int rotation){
        if(subject==null)return null;
        PointF anchor=selected!=null?selected:new PointF(subject.centerX(),subject.centerY());
        String name=selected!=null?"所选位置":subjectName;
        float dx=anchor.x-.5f,dy=anchor.y-.5f;
        String position=Math.max(Math.abs(dx),Math.abs(dy))<.04f?"居中":
                Math.abs(dx)>Math.abs(dy)?(dx<0?"偏左":"偏右"):(dy<0?"偏上":"偏下");
        PointF aim=new PointF(anchor.x,anchor.y);
        String reason="平衡两侧空间";
        if(selected!=null){
            reason="突出所选细节";
        }else if(subject.width()>.92f||subject.height()>.92f){
            reason="主体贴边，可稍退一步";
        }else{
            boolean vertical=rotation%180!=0;
            float low=vertical?subject.top:subject.left;
            float high=vertical?subject.bottom:subject.right;
            float room=(crop.width()-(high-low))*.5f-.05f;
            if(room>.05f&&low>.09f&&high<.91f){
                // Compare equally sized strips, keeping extra space on the quieter side.
                float strip=Math.min(.22f,Math.min(low,1-high)-.015f);
                float before=detail(thumbnail,vertical,low-strip-.015f,low-.015f);
                float after=detail(thumbnail,vertical,high+.015f,high+strip+.015f);
                if(Math.abs(before-after)>10&&Math.max(before,after)>Math.min(before,after)*1.65f){
                    float shift=Math.min(room,crop.width()*.15f)*(before>after?1:-1);
                    if(vertical)aim.y+=shift;
                    else aim.x+=shift;
                    String side=vertical?(shift>0?"下":"上"):(shift>0?"右":"左");
                    reason="保留"+side+"侧简洁背景";
                }
            }
        }
        return new Direction(anchor,aim,name+position+" · "+reason);
    }

    private static float detail(Bitmap image,boolean vertical,float start,float end){
        int w=image.getWidth(),h=image.getHeight();
        int left=vertical?0:Math.round(start*w),right=vertical?w:Math.round(end*w);
        int top=vertical?Math.round(start*h):0,bottom=vertical?Math.round(end*h):h;
        int total=0,count=0;
        for(int y=top+1;y<bottom;y++)for(int x=left+1;x<right;x++){
            int l=luma(image.getPixel(x,y));
            total+=Math.abs(l-luma(image.getPixel(x-1,y)))+Math.abs(l-luma(image.getPixel(x,y-1)));
            count+=2;
        }
        return (float)total/Math.max(1,count);
    }
    private static int luma(int rgb){
        return (Color.red(rgb)+2*Color.green(rgb)+Color.blue(rgb))/4;
    }
    String advice(Bitmap sample,PointF selected){
        RectF area=selected==null?subject:window(selected.x,selected.y,.23f);
        String name=selected!=null?"所选区域":subjectName;
        int w=sample.getWidth(),h=sample.getHeight();
        int[] rgb=new int[w*h];
        sample.getPixels(rgb,0,w,0,0,w,h);
        int count=0,light=0,bright=0,background=0;
        for(int i=0;i<rgb.length;i++){
            int value=Coach.luma(rgb[i]);
            if(area==null||area.contains((i%w+.5f)/w,(i/w+.5f)/h)){
                count++;light+=value;
                if(value>=249)bright++;
            }else background+=value;
        }
        if(count<12)return "主体太小 · 请靠近后重选";
        float mean=(float)light/count;
        int rest=rgb.length-count;
        if(area!=null&&rest>rgb.length*.12f&&mean<100&&background/(float)rest>mean+65)
            return name+"比背景暗 · 换个角度或补光";
        if(mean<44)return (area==null?"画面":name)+"偏暗 · 靠近光源或补光";
        if(bright>count*.22f)return (area==null?"画面":name)+"亮部接近纯白 · 试降曝光";
        if(area==null)return "未找到明确主体 · 请长按指定";
        // An estimated tap region is not a measured object boundary.
        if(selected==null){
            if(area.width()>.93f||area.height()>.93f)return name+"撑满画面 · 想拍全可退一步";
            if(area.left<.025f)return name+"贴左边 · 向左多留一点";
            if(area.right>.975f)return name+"贴右边 · 向右多留一点";
            if(area.top<.025f)return name+"贴上沿 · 上方多留一点";
            if(area.bottom>.975f)return name+"贴下沿 · 下方多留一点";
            if(area.width()*area.height()<.035f)return name+"占比小 · 可靠近一些";
        }
        return name+"亮度适中 · 检查边界后拍摄";
    }

    boolean stillPresent(Composition original,PointF expected){
        if(!detected||original.subject==null)return false;
        if(!subjectName.equals(original.subjectName)&&!"主体".equals(subjectName)
                &&!"主体".equals(original.subjectName))return false;
        float size=subject.width()*subject.height();
        float initial=original.subject.width()*original.subject.height();
        return size>initial*.32f&&size<initial*3
                &&Math.abs(subject.centerX()-expected.x)<.18f
                &&Math.abs(subject.centerY()-expected.y)<.18f;
    }
    /** Keep display geometry independent of individual detector frames. UI thread only. */
    static final class Stabilizer {
        private Composition visible,pending;
        private int confirmations;
        void reset(){visible=pending=null;confirmations=0;}
        private static float distance(RectF a,RectF b){
            if(a==null||b==null)return a==b?0:1;
            return Math.max(Math.max(Math.abs(a.left-b.left),Math.abs(a.right-b.right)),
                    Math.max(Math.abs(a.top-b.top),Math.abs(a.bottom-b.bottom)));
        }
        private static float difference(Composition a,Composition b){
            if(a==null||b==null)return a==b?0:1;
            if(a.detected!=b.detected)return 1;
            return Math.max(distance(a.subject,b.subject),distance(a.crop,b.crop));
        }
        private static RectF follow(RectF old,RectF next){
            if(old==null||next==null||distance(old,next)>.22f)return next;
            if(distance(old,next)<.025f)return old;
            return new RectF((old.left+next.left)/2,(old.top+next.top)/2,
                    (old.right+next.right)/2,(old.bottom+next.bottom)/2);
        }
        Composition offer(Composition next){
            float motion=difference(visible,next);
            if(motion>.12f){
                if(confirmations==0||difference(pending,next)>.12f){pending=next;confirmations=1;}
                else confirmations++;
                if(confirmations<(visible==null?2:3))return visible;
                visible=next;
            }else if(next!=null){
                visible=new Composition(follow(visible.subject,next.subject),follow(visible.crop,next.crop),
                        next.first,next.second,next.reason,next.subjectName);
            }
            pending=null;confirmations=0;return visible;
        }
    }
    static final class Analyzer {
        final Context context;
        Interpreter detector;
        boolean unavailable;
        String detectedName;
        final int[] pixels=new int[300*300];
        final ByteBuffer input=ByteBuffer.allocateDirect(300*300*3).order(ByteOrder.nativeOrder());
        Analyzer(Context context){this.context=context;}
        void close(){if(detector!=null)detector.close();}
        RectF detect(Bitmap frame,PointF point,RectF previous,int rotation){
            detectedName=null;
            if(unavailable)return null;
            try{
                if(detector==null){
                    try(InputStream in=context.getAssets().open("subject.tflite");ByteArrayOutputStream out=new ByteArrayOutputStream()){
                        byte[] chunk=new byte[16384];int n;while((n=in.read(chunk))!=-1)out.write(chunk,0,n);
                        ByteBuffer model=ByteBuffer.allocateDirect(out.size()).order(ByteOrder.nativeOrder());model.put(out.toByteArray());model.rewind();
                        detector=new Interpreter(model,new Interpreter.Options().setNumThreads(2));
                    }
                }
                Bitmap b=Bitmap.createScaledBitmap(frame,300,300,true);b.getPixels(pixels,0,300,0,0,300,300);if(b!=frame)b.recycle();
                // Rotate the model input upright, then map its boxes back to preview coordinates.
                input.rewind();
                for(int i=0;i<pixels.length;i++){
                    int index=i;
                    if(rotation==90)index=(299-i%300)*300+i/300;
                    if(rotation==180)index=pixels.length-1-i;
                    if(rotation==270)index=(i%300)*300+299-i/300;
                    int p=pixels[index];
                    input.put((byte)Color.red(p));input.put((byte)Color.green(p));input.put((byte)Color.blue(p));
                }
                input.rewind();
                int count=detector.getOutputTensor(0).shape()[1];
                float[][][] bounds=new float[1][count][4];float[][] scores=new float[1][count];
                float[][] classes=new float[1][count];
                Map<Integer,Object> outputs=new HashMap<>();outputs.put(0,bounds);outputs.put(1,classes);outputs.put(2,scores);outputs.put(3,new float[1]);
                detector.runForMultipleInputsOutputs(new Object[]{input},outputs);
                RectF best=null;float rank=-10;
                for(int i=0;i<count;i++){
                    if(scores[0][i]<.40f)continue;
                    float[] a=bounds[0][i];
                    RectF r=oriented(new RectF(a[1],a[0],a[3],a[2]),(360-rotation)%360,false);
                    if(!r.intersect(0,0,1,1)||point!=null&&!r.contains(point.x,point.y))continue;
                    float area=r.width()*r.height();
                    float score=scores[0][i]+(point==null?.3f*Math.min(.30f,area)-.65f*Math.max(0,area-.55f):-.6f*area);
                    if(previous!=null&&previous.contains(r.centerX(),r.centerY())
                            &&Math.abs(previous.width()-r.width())<.15f)score+=.10f;
                    if(score>rank){
                        rank=score;best=r;
                        detectedName=scores[0][i]>=.55f?objectName(Math.round(classes[0][i])):"主体";
                    }
                }
                return best;
            }catch(IOException|RuntimeException|LinkageError e){unavailable=true;android.util.Log.w("LumaVision","Subject detector unavailable",e);return null;}
        }
        // Zero-based labels from the bundled SSD MobileNet COCO model.
        private String objectName(int id){
            if(id>=51&&id<=60)return "食物";
            switch(id){
                case 0:return "人物";
                case 1:return "自行车";
                case 2:return "汽车";
                case 15:return "鸟";
                case 16:return "猫";
                case 17:return "狗";
                case 43:return "瓶子";
                case 45:case 46:return "杯子";
                case 50:return "碗";
                case 61:return "椅子";
                case 63:return "盆栽";
                case 66:return "桌面";
                case 71:return "屏幕";
                case 72:return "笔记本电脑";
                case 73:return "鼠标";
                case 75:return "键盘";
                case 76:return "手机";
                case 83:return "书";
                default:return "主体";
            }
        }
        Composition analyze(Bitmap frame,PointF point,Composition previous,float floor,String scene,int rotation){
            RectF target=detect(frame,point,previous==null?null:previous.subject,rotation);
            // A broad, unnamed box (or the table beneath the object) is weak evidence
            // for a deliberately selected detail. Review the point without claiming a boundary.
            if(point!=null&&target!=null&&("主体".equals(detectedName)||"桌面".equals(detectedName))
                    &&target.width()*target.height()>.12f)target=null;
            String name=target==null?null:detectedName;
            if(target==null&&point!=null)target=window(point.x,point.y,.23f);
            float extent=target==null?1:clamp(Math.max(target.width(),target.height())*1.35f+.10f,Math.max(.48f,floor),1);
            RectF crop=target==null?new RectF(0,0,1,1):window(target.centerX(),target.centerY(),extent);
            if(previous!=null&&target!=null&&previous.subject!=null&&previous.crop.contains(target)&&
                    Math.abs(crop.centerX()-previous.crop.centerX())<.045&&Math.abs(crop.centerY()-previous.crop.centerY())<.045&&
                    Math.abs(previous.crop.width()-extent)<.08)crop=previous.crop;
            RectF sample=target==null?crop:target;int r=0,g=0,b=0;
            for(int y=0;y<12;y++)for(int x=0;x<12;x++){
                int p=frame.getPixel((int)((sample.left+sample.width()*(x+.5f)/12)*frame.getWidth()),(int)((sample.top+sample.height()*(y+.5f)/12)*frame.getHeight()));
                r+=Color.red(p);g+=Color.green(p);b+=Color.blue(p);
            }
            boolean dark=(r+2*g+b)/576<85,warm=r-b>18*144;
            int first=dark?18:warm?2:scene.startsWith("风景")?6:scene.startsWith("美食")?1:10;
            int second=warm?3:dark?5:7;
            String reason=dark?"暗部偏多 · 柔雾提亮，夜航保留暗调":warm?"暖光较强 · 薄荷降暖，琥珀保留暖色":
                scene.startsWith("风景")?"风景 · 海岸突出冷色，奶油柔化反差":scene.startsWith("美食")?"美食 · 晴日突出色彩，奶油柔化反差":"胶片保留层次，奶油降低反差";
            return new Composition(target,crop,first,second,reason,name);
        }
    }
}
