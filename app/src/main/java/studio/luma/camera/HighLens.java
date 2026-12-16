package studio.luma.camera;

import android.graphics.ImageFormat;
import android.hardware.camera2.*;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.os.Build;
import android.util.Size;
import android.util.SizeF;
import java.util.*;

final class HighLens {
    final String device,physical;
    final Size jpeg;
    final boolean maximumMode;
    final double angleRatio;
    HighLens(String device,String physical,Size jpeg,boolean maximumMode,double ratio){
        this.device=device;this.physical=physical;this.jpeg=jpeg;this.maximumMode=maximumMode;this.angleRatio=ratio;
    }
    String name(){
        if(angleRatio<0.82)return String.format(Locale.ROOT,"%.1f× 超广角",angleRatio);
        if(angleRatio>1.4)return String.format(Locale.ROOT,"%.1f× 长焦",angleRatio);
        return "1× 主摄";
    }
    static double field(CameraCharacteristics c){
        float[] focal=c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        SizeF sensor=c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
        return focal==null||focal.length==0||sensor==null||sensor.getWidth()<=0?0:focal[0]/sensor.getWidth();
    }
    static Size largest(StreamConfigurationMap map){
        if(map==null)return null;
        Size best=null;
        for(Size[] sizes:new Size[][]{map.getOutputSizes(ImageFormat.JPEG),map.getHighResolutionOutputSizes(ImageFormat.JPEG)}){
            if(sizes!=null)for(Size s:sizes)if(pixels(s)>pixels(best))best=s;
        }
        return best;
    }
    static long pixels(Size s){return s==null?0:(long)s.getWidth()*s.getHeight();}
    static List<HighLens> available(CameraManager manager)throws CameraAccessException{
        String[] publicIds=manager.getCameraIdList();
        Map<String,String> routes=new LinkedHashMap<>();
        for(String id:publicIds)routes.put(id,id);
        if(Build.VERSION.SDK_INT>=29)for(String id:publicIds){
            CameraCharacteristics logical=manager.getCameraCharacteristics(id);
            for(String physical:logical.getPhysicalCameraIds())routes.putIfAbsent(physical,id);
        }
        List<HighLens> result=new ArrayList<>();double base=0;
        for(Map.Entry<String,String> route:routes.entrySet()){
            CameraCharacteristics c;
            try{c=manager.getCameraCharacteristics(route.getKey());}catch(IllegalArgumentException e){continue;}
            if(!Integer.valueOf(CameraCharacteristics.LENS_FACING_BACK).equals(c.get(CameraCharacteristics.LENS_FACING)))continue;
            double field=field(c);if(field<=0)continue;
            if(base==0)base=field;
            Size normal=largest(c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP));
            Size maximum=Build.VERSION.SDK_INT>=31?largest(c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION)):null;
            boolean useMax=pixels(maximum)>pixels(normal);
            Size jpeg=useMax?maximum:normal;if(jpeg==null)continue;
            HighLens item=new HighLens(route.getValue(),route.getKey().equals(route.getValue())?null:route.getKey(),jpeg,useMax,field/base);
            int match=-1;
            for(int i=0;i<result.size();i++)if(Math.abs(Math.log(item.angleRatio/result.get(i).angleRatio))<0.07){match=i;break;}
            if(match<0)result.add(item);else if(pixels(item.jpeg)>pixels(result.get(match).jpeg))result.set(match,item);
        }
        result.sort(Comparator.comparingDouble(item->item.angleRatio));return result;
    }
}
