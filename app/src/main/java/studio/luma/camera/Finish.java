package studio.luma.camera;

import android.graphics.*;
import android.media.FaceDetector;

final class Finish {
    static final String[] TONES={"阴影曲线","中间调曲线","高光曲线","颗粒","暗角","模糊","锐化","人像背景虚化","肤色柔化"};
    static final String[] BANDS={"红","黄","绿","青","蓝","洋红"};
    static final int COUNT=34;
    static int clamp(float v){return Math.max(0,Math.min(255,Math.round(v)));}
    // Apply the same recipe to preview and export, inside the photograph only.
    static void apply(Bitmap image,int left,int top,int w,int h,int[] a,float[] split,float strength){
        boolean active=false,hsl=false;
        for(int i=5;i<32;i++){active|=a[i]!=0;if(i>=14)hsl|=a[i]!=0;}
        for(float v:split)active|=v*strength!=0;
        if(!active)return;
        Bitmap soft=null;
        if(a[10]+a[11]+a[12]+a[13]>0){
            float radius=Math.max(2,Math.min(w,h)*(.003f+.00032f*Math.max(a[10],a[12])));
            int bw=Math.max(1,Math.round(w/radius)),bh=Math.max(1,Math.round(h/radius));
            Bitmap mini=Bitmap.createBitmap(bw,bh,Bitmap.Config.ARGB_8888);
            new Canvas(mini).drawBitmap(image,new Rect(left,top,left+w,top+h),new Rect(0,0,bw,bh),new Paint(Paint.FILTER_BITMAP_FLAG));
            soft=Bitmap.createScaledBitmap(mini,w,h,true);if(soft!=mini)mini.recycle();
        }
        PointF face=null;float eye=0;
        if(a[12]>0||a[13]>0){
            int fh=Math.max(24,Math.min(800,Math.round(240f*h/w)));
            Bitmap rgb=Bitmap.createBitmap(240,fh,Bitmap.Config.RGB_565);
            new Canvas(rgb).drawBitmap(image,new Rect(left,top,left+w,top+h),new Rect(0,0,240,fh),new Paint(2));
            FaceDetector.Face[] found=new FaceDetector.Face[1];
            if(new FaceDetector(240,fh,1).findFaces(rgb,found)>0){
                face=new PointF();found[0].getMidPoint(face);face.x/=240;face.y/=fh;eye=found[0].eyesDistance()/240;
            }
            rgb.recycle();
        }
        int[] row=new int[w],blur=new int[w];float[] hsv=new float[3];
        int[] curve=new int[256];int[] ys={0,64+a[5]/2,128+a[6]/2,192+a[7]/2,255};
        for(int v=0;v<256;v++){int k=Math.min(3,v/64);float t=(v-k*64f)/(k==3?63:64);curve[v]=clamp(ys[k]+t*(ys[k+1]-ys[k]));}
        for(int y=0;y<h;y++){
            image.getPixels(row,0,w,left,top+y,w,1);if(soft!=null)soft.getPixels(blur,0,w,0,y,w,1);
            float ny=(y+.5f)/h;
            for(int x=0;x<w;x++){
                int p=row[x];float r=Color.red(p),g=Color.green(p),b=Color.blue(p),nx=(x+.5f)/w;
                if(soft!=null){
                    float k=a[10]/100f-a[11]/75f;
                    if(face!=null){
                        float dx=(nx-face.x)/(eye*2.1f),dy=((ny-face.y)*h/w-eye*1.6f)/(eye*4.6f);
                        float mask=Math.min(1,Math.max(0,(dx*dx+dy*dy-.7f)*2));
                        k+=mask*a[12]/100f;
                        if(r>g&&g>b&&r-b>12)k+=(1-mask)*a[13]/155f;
                    }
                    k=Math.min(1,k);int q=blur[x];r+=(Color.red(q)-r)*k;g+=(Color.green(q)-g)*k;b+=(Color.blue(q)-b)*k;
                }
                float lum=(r*.299f+g*.587f+b*.114f)/255;
                float lo=Math.max(0,1-2*lum)*strength,hi=Math.max(0,2*lum-1)*strength;
                r=curve[clamp(r)]+lo*split[0]+hi*split[3];g=curve[clamp(g)]+lo*split[1]+hi*split[4];b=curve[clamp(b)]+lo*split[2]+hi*split[5];
                if(hsl){
                    // Work in HSL so the lightness control preserves hue.
                    float max=Math.max(r,Math.max(g,b)),min=Math.min(r,Math.min(g,b)),ch=max-min;
                    if(ch>1){
                        float l=Math.max(.001f,Math.min(.999f,(max+min)/510));
                        Color.RGBToHSV(clamp(r),clamp(g),clamp(b),hsv);
                        float sector=hsv[0]/60;int i=((int)sector)%6,j=(i+1)%6;float t=sector-(int)sector;
                        int u=14+i*3,v=14+j*3;
                        float sat=Math.min(1,ch/255/(1-Math.abs(2*l-1)));
                        hsv[0]=(hsv[0]+360+(a[u]*(1-t)+a[v]*t)*.4f)%360;
                        sat=Math.min(1,Math.max(0,sat*(1+(a[u+1]*(1-t)+a[v+1]*t)/100)));
                        l=Math.min(1,Math.max(0,l+(a[u+2]*(1-t)+a[v+2]*t)/250));
                        hsv[2]=l+sat*Math.min(l,1-l);hsv[1]=hsv[2]==0?0:2*(1-l/hsv[2]);
                        int q=Color.HSVToColor(hsv);r=Color.red(q);g=Color.green(q);b=Color.blue(q);
                    }
                }
                float dx=nx-.5f,dy=ny-.5f;
                float shade=1-a[9]*.016f*(dx*dx+dy*dy);
                int hash=x*374761393+y*668265263;hash=(hash^(hash>>>13))*1274126177;
                float noise=((hash>>>24)-127)*a[8]*.0023f;
                row[x]=Color.rgb(clamp(r*shade+noise),clamp(g*shade+noise),clamp(b*shade+noise));
            }
            image.setPixels(row,0,w,left,top+y,w,1);
        }
        if(soft!=null)soft.recycle();
    }
}
