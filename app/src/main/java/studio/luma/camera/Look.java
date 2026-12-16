package studio.luma.camera;

import android.graphics.*;
import org.json.*;
import java.util.*;

final class Look {
    String name;
    final float[] split=new float[6];
    int[] recipe=new int[Finish.COUNT];int power=100;
    // Exposure in EV, contrast and saturation multipliers, warmth and tint offsets.
    final float ev, contrast, saturation, warmth, tint;
    final float[] gain, bias;
    Look(String n,float e,float c,float s,float w,float t) {
        this(n,e,c,s,w,t,new float[]{1,1,1},new float[3]);
    }
    Look(String n,float e,float c,float s,float w,float t,float[] g,float[] b) {
        name=n; ev=e; contrast=c; saturation=s; warmth=w; tint=t; gain=g; bias=b;
    }
    static ArrayList<Look> library() {
        return new ArrayList<>(Arrays.asList(
            new Look("原片",0,1,1,0,0), new Look("晴日",.12f,.96f,1.12f,8,0),
            new Look("薄荷",.1f,.92f,.84f,-6,-6), new Look("琥珀",.03f,1.12f,.85f,17,3),
            new Look("银盐",0,1.20f,0,0,0), new Look("夜航",-.15f,1.19f,.78f,-12,4),
            new Look("海岸",.06f,1.04f,1.19f,-9,-3), new Look("奶油",.16f,.82f,.79f,10,1),
            new Look("暮紫",-.04f,.94f,.9f,-5,14), new Look("茶褐",-.05f,1.05f,.45f,16,2),
            new Look("胶片 400",.04f,.9f,.93f,5,4), new Look("北境",.09f,1.1f,.64f,-16,0),
            new Look("桃色",.13f,.93f,.94f,7,9), new Look("森林",-.09f,1.15f,1.07f,-1,-9),
            new Look("赤陶",-.08f,1.1f,.79f,19,7), new Look("雪线",.21f,.92f,.6f,-5,1),
            new Look("旧报",.04f,.83f,.06f,9,0), new Look("硬光",-.06f,1.39f,.92f,0,0),
            new Look("柔雾",.21f,.76f,.84f,0,2), new Look("蓝调",-.13f,1.04f,.71f,-20,0),
            new Look("霓虹",-.04f,1.22f,1.36f,-6,10), new Look("蜜柚",.08f,1.01f,1.21f,14,4),
            new Look("铅灰",-.12f,.93f,.08f,-4,0), new Look("日落",-.04f,1.08f,1.22f,22,1)
        ));
    }
    ColorMatrixColorFilter filter(int strength, int[] adjustments) {
        float k=strength/100f;
        float c=(1+k*(contrast-1))*(1+adjustments[1]/130f);
        float mult=(float)Math.pow(2,ev*k+adjustments[0]/50f)*c;
        float warm=warmth*k+adjustments[3]*.35f;
        float green=tint*k+adjustments[4]*.3f;
        float[] offsets={warm+green*.3f,-green,-warm+green*.3f};
        float[] m=new float[20];
        for(int i=0;i<3;i++){
            m[i*5+i]=mult*(1+k*(gain[i]-1));
            m[i*5+4]=128*(1-c)+offsets[i]+bias[i]*k;
        }
        m[18]=1;
        ColorMatrix matrix=new ColorMatrix();
        matrix.setSaturation(Math.max(0,(1+k*(saturation-1))*(1+adjustments[2]/100f)));
        matrix.postConcat(new ColorMatrix(m));
        return new ColorMatrixColorFilter(matrix);
    }
    // Match channel means and spreads. Bounds limit casts from nearly flat references.
    static Look sample(Bitmap reference,String name){
        Bitmap thumb=Bitmap.createScaledBitmap(reference,80,80,true);
        double[] sum=new double[3],square=new double[3],weights=new double[2],cast=new double[6]; int count=6400;
        for(int y=0;y<80;y++) for(int x=0;x<80;x++){
            int p=thumb.getPixel(x,y),lum=Coach.luma(p);
            for(int zone=0;zone<2;zone++){
                double weight=Math.max(0,zone==0?(128-lum)/128.0:(lum-128)/127.0);
                weights[zone]+=weight;
                for(int c=0;c<3;c++)cast[zone*3+c]+=weight*(((p>>(16-c*8))&255)-lum);
            }
            for(int i=0;i<3;i++){
                int v=(p>>(16-i*8))&255; sum[i]+=v; square[i]+=v*v;
            }
        }
        float[] g=new float[3],b=new float[3];
        for(int i=0;i<3;i++){
            double mean=sum[i]/count,sd=Math.sqrt(Math.max(0,square[i]/count-mean*mean));
            g[i]=(float)Math.max(.72,Math.min(1.35,sd/58));
            b[i]=(float)Math.max(-45,Math.min(45,mean-128*g[i]));
        }
        if(thumb!=reference)thumb.recycle();
        Look look=new Look(name,0,1,1,0,0,g,b);
        for(int i=0;i<6;i++)if(weights[i/3]>12)look.split[i]=(float)Math.max(-40,Math.min(40,cast[i]/weights[i/3]));
        return look;
    }
    JSONObject json() throws JSONException {
        JSONArray a=new JSONArray();
        for(float n:gain)a.put(n);
        for(float n:bias)a.put(n);
        return new JSONObject().put("name",name).put("channels",a).put("base",new JSONArray(new float[]{ev,contrast,saturation,warmth,tint})).put("zones",new JSONArray(split)).put("power",power).put("recipe",new JSONArray(recipe));
    }
    static Look read(JSONObject o) throws JSONException{
        JSONArray a=o.getJSONArray("channels"); float[] g=new float[3],b=new float[3];
        for(int i=0;i<3;i++){g[i]=(float)a.getDouble(i);b[i]=(float)a.getDouble(i+3);}
        JSONArray base=o.optJSONArray("base"),z=o.optJSONArray("zones"),v=o.optJSONArray("recipe");
        float[] f={0,1,1,0,0};
        if(base!=null)for(int i=0;i<5;i++)f[i]=(float)base.getDouble(i);
        String title=o.getString("name").trim();
        if(title.isEmpty()||title.length()>64)throw new JSONException("name");
        for(int i=0;i<3;i++)if(!(g[i]>=0&&g[i]<=4&&Math.abs(b[i])<=128))throw new JSONException("channels");
        if(!(Math.abs(f[0])<=3&&f[1]>=0&&f[1]<=4&&f[2]>=0&&f[2]<=4&&Math.abs(f[3])<=100&&Math.abs(f[4])<=100))throw new JSONException("base");
        Look result=new Look(title,f[0],f[1],f[2],f[3],f[4],g,b);
        result.power=Math.max(0,Math.min(100,o.optInt("power",100)));
        if(z!=null)for(int i=0;i<6;i++)result.split[i]=(float)Math.max(-64,Math.min(64,z.getDouble(i)));
        if(v!=null)for(int i=0;i<result.recipe.length;i++)result.recipe[i]=Math.max(i>=8&&i<=13?0:-100,Math.min(100,v.optInt(i)));
        return result;
    }
}
