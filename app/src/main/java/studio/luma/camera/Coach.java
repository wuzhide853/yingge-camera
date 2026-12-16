package studio.luma.camera;

import android.graphics.*;
import android.media.FaceDetector;

final class Coach {
    // Input is the visible viewfinder, in display coordinates including selfie mirroring.
    static String advise(Bitmap frame){
        int w=frame.getWidth(),h=frame.getHeight();
        Bitmap rgb=frame.copy(Bitmap.Config.RGB_565,false);
        FaceDetector.Face[] faces=new FaceDetector.Face[4];
        int n;
        try { n=new FaceDetector(w,h,faces.length).findFaces(rgb,faces); }
        finally { rgb.recycle(); }
        double light=0,weight=0,cx=0,cy=0;int count=0,clipped=0;
        for(int y=4;y<h;y+=4) for(int x=4;x<w;x+=4){
            int l=luma(frame.getPixel(x,y)); light+=l; count++; if(l>246)clipped++;
            int edge=Math.abs(l-luma(frame.getPixel(x-4,y)))+Math.abs(l-luma(frame.getPixel(x,y-4)));
            weight+=edge; cx+=x*edge;cy+=y*edge;
        }
        if(count==0)return "正在观察画面";
        if(light/count<45)return "画面偏暗，试着靠近光源或提高曝光";
        if(clipped>count*.29)return "亮部细节较少，试着降低曝光";
        if(n>0){
            FaceDetector.Face face=faces[0];
            for(int i=1;i<n;i++)if(faces[i].eyesDistance()>face.eyesDistance())face=faces[i];
            PointF eyes=new PointF();face.getMidPoint(eyes);
            if(eyes.y/h<.18)return "人物靠近上沿，给头顶留一点空间";
            if(eyes.y/h>.53)return "上方留白较多，让眼睛靠近上方三分线";
            if(n>1)return "多人入镜，留意两侧人物与边框的距离";
            return "人物位置舒展，可以等一个自然的眼神";
        }
        if(weight/count<9)return "画面纹理较少，可以寻找更鲜明的主体";
        double x=cx/weight/w,y=cy/weight/h;
        if(x<.31||x>.69)return "细节集中在一侧，给主体朝向留些空间";
        if(y>.66)return "视觉重心偏低，可减少上方留白";
        return "试着把主体放在最近的三分线交点";
    }
    static int luma(int c){return (77*Color.red(c)+150*Color.green(c)+29*Color.blue(c))>>8;}
}
