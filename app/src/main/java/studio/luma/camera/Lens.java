package studio.luma.camera;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.*;
import android.hardware.camera2.*;
import android.hardware.camera2.params.*;
import android.media.*;
import android.os.*;
import android.util.*;
import android.view.*;
import java.nio.ByteBuffer;
import java.util.Arrays;

final class Lens implements TextureView.SurfaceTextureListener {
    interface Listener { void status(String msg); void shot(byte[] jpeg); void ready(); }
    final TextureView view; final CameraManager manager; final Listener listener;
    final Handler handler=new Handler(Looper.getMainLooper());
    CameraDevice device; CameraCaptureSession session; CaptureRequest.Builder preview;
    CameraCharacteristics info; ImageReader reader; Surface display; Size size;
    boolean active,front,torch,busy; int ev,rotation,generation; float zoom=1;
    HighLens high;
    int shotRotation;
    long photoPixels=12000000;
    boolean waitingFocus;
    int focusAttempt;
    final CameraCaptureSession.CaptureCallback focusResult=new CameraCaptureSession.CaptureCallback(){
        public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest request,TotalCaptureResult result){
            if(s!=session||!waitingFocus)return;
            Integer state=result.get(CaptureResult.CONTROL_AF_STATE);
            if(state==null)return;
            if(state==CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED){
                waitingFocus=false;takePicture();
            }else if(state==CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED){
                abortFocus("未能对准焦点，请轻点主体后重试");
            }
        }
    };
    int wb=CaptureRequest.CONTROL_AWB_MODE_AUTO,iso=100,flash=CaptureRequest.CONTROL_AE_MODE_ON;
    long shutterNs=10000000L;
    boolean manual,hdr;
    static boolean supports(int[] options,int value){
        if(options!=null)for(int option:options)if(option==value)return true;
        return false;
    }
    boolean supportsManual(){return info!=null&&supports(info.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES),
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR);}
    void resetPro(){manual=hdr=false;wb=CaptureRequest.CONTROL_AWB_MODE_AUTO;flash=CaptureRequest.CONTROL_AE_MODE_ON;}
    Lens(Context context,TextureView v,Listener l){
        view=v;listener=l;manager=(CameraManager)context.getSystemService(Context.CAMERA_SERVICE);
        view.setSurfaceTextureListener(this);
    }
    void start(){ if(active)return; active=true;if(view.isAvailable())open(); }
    void stop(){active=false;close();}
    void close(){
        generation++;focusAttempt++;waitingFocus=false;busy=false;preview=null;
        if(session!=null){session.close();session=null;}
        if(device!=null){device.close();device=null;}
        if(reader!=null){reader.close();reader=null;}
        if(display!=null){display.release();display=null;}
    }
    static Size choose(Size[] sizes,long cap,double aspect){
        Size best=sizes[0];double score=Double.MAX_VALUE;
        for(Size s:sizes){
            long pixels=(long)s.getWidth()*s.getHeight();
            double rank=Math.abs(Math.log((double)s.getWidth()/s.getHeight()/aspect))*8+
                Math.abs(Math.log((double)pixels/cap))*(pixels>cap?2:0.25);
            if(rank<score){score=rank;best=s;}
        }
        return best;
    }
    @SuppressLint("MissingPermission")
    void open(){
        close(); final int id=generation;
        try{
            String selected=null;
            for(String key:manager.getCameraIdList()){
                Integer facing=manager.getCameraCharacteristics(key).get(CameraCharacteristics.LENS_FACING);
                if(facing!=null && facing==(front?0:1)){selected=key;break;}
            }
            final HighLens route=front?null:high;
            if(route!=null)selected=route.device;
            if(selected==null){listener.status("此设备没有所选镜头，可切换镜头或导入照片");return;}
            info=manager.getCameraCharacteristics(route!=null&&route.physical!=null?route.physical:selected);
            StreamConfigurationMap map=info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size jpeg=route!=null?route.jpeg:choose(map.getOutputSizes(ImageFormat.JPEG),Math.round(photoPixels*1.05),4.0/3);
            size=choose(map.getOutputSizes(SurfaceTexture.class),2764800,(double)jpeg.getWidth()/jpeg.getHeight());
            reader=ImageReader.newInstance(jpeg.getWidth(),jpeg.getHeight(),ImageFormat.JPEG,2);
            reader.setOnImageAvailableListener(r->{
                if(id!=generation)return;
                try(Image img=r.acquireLatestImage()){
                    if(img==null)return;
                    ByteBuffer buf=img.getPlanes()[0].getBuffer();byte[] data=new byte[buf.remaining()];buf.get(data);
                    busy=false;resumeFocus();listener.shot(data);
                }catch(RuntimeException e){busy=false;listener.status("照片读取失败，请重试");}
            },handler);
            manager.openCamera(selected,new CameraDevice.StateCallback(){
                public void onOpened(CameraDevice d){
                    if(id!=generation){d.close();return;}device=d;
                    try{
                        SurfaceTexture t=view.getSurfaceTexture();t.setDefaultBufferSize(size.getWidth(),size.getHeight());
                        display=new Surface(t); transform();
                        preview=d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                        preview.addTarget(display);
                        CameraCaptureSession.StateCallback callback=new CameraCaptureSession.StateCallback(){
                            public void onConfigured(CameraCaptureSession s){
                                if(id!=generation){s.close();return;}session=s;update();listener.ready();
                            }
                            public void onConfigureFailed(CameraCaptureSession s){if(id==generation)fail("镜头配置失败，试试切换镜头");}
                        };
                        OutputConfiguration liveOut=new OutputConfiguration(display),photoOut=new OutputConfiguration(reader.getSurface());
                        if(route!=null&&route.physical!=null){liveOut.setPhysicalCameraId(route.physical);photoOut.setPhysicalCameraId(route.physical);}
                        if(Build.VERSION.SDK_INT>=31&&route!=null&&route.maximumMode)photoOut.addSensorPixelModeUsed(CaptureRequest.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION);
                        d.createCaptureSessionByOutputConfigurations(Arrays.asList(liveOut,photoOut),callback,handler);
                    }catch(Exception e){fail("预览启动失败，请重新打开镜头");}
                }
                public void onDisconnected(CameraDevice d){d.close();if(id==generation)fail("镜头连接已断开");}
                public void onError(CameraDevice d,int error){d.close();if(id==generation)fail("镜头不可用，可能正被其他应用占用");}
            },handler);
        }catch(Exception e){fail("无法打开镜头，请检查相机权限");}
    }
    void fail(String message){close();listener.status(message);}
    void transform(){
        if(size==null||view.getHeight()==0)return;
        Integer sensor=info.get(CameraCharacteristics.SENSOR_ORIENTATION);
        boolean swap=(sensor!=null && sensor%180!=0);
        float ratio=swap?(float)size.getHeight()/size.getWidth():(float)size.getWidth()/size.getHeight();
        float factor=ratio*view.getHeight()/view.getWidth();Matrix m=new Matrix();
        m.setScale(Math.max(1,factor),Math.max(1,1/factor),view.getWidth()/2f,view.getHeight()/2f);
        view.setTransform(m);
    }
    Rect crop(){
        Rect full=info.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        int dx=(int)(full.width()*(1-1/zoom)/2),dy=(int)(full.height()*(1-1/zoom)/2);
        return new Rect(full.left+dx,full.top+dy,full.right-dx,full.bottom-dy);
    }
    float maxZoom(){Float z=info==null?null:info.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);return z==null?1:z;}
    boolean hasTorch(){return info!=null&&Boolean.TRUE.equals(info.get(CameraCharacteristics.FLASH_INFO_AVAILABLE));}
    void config(CaptureRequest.Builder b){
        zoom=Math.max(1,Math.min(maxZoom(),zoom)); b.set(CaptureRequest.SCALER_CROP_REGION,crop());
        Range<Integer> range=info.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
        if(range!=null)b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,range.clamp(ev));
        if(hasTorch())b.set(CaptureRequest.FLASH_MODE,torch?CaptureRequest.FLASH_MODE_TORCH:CaptureRequest.FLASH_MODE_OFF);
        if(supports(info.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES),wb))b.set(CaptureRequest.CONTROL_AWB_MODE,wb);
        if(hdr&&!manual&&supports(info.get(CameraCharacteristics.CONTROL_AVAILABLE_SCENE_MODES),CaptureRequest.CONTROL_SCENE_MODE_HDR)){
            b.set(CaptureRequest.CONTROL_MODE,CaptureRequest.CONTROL_MODE_USE_SCENE_MODE);
            b.set(CaptureRequest.CONTROL_SCENE_MODE,CaptureRequest.CONTROL_SCENE_MODE_HDR);
        }else b.set(CaptureRequest.CONTROL_MODE,CaptureRequest.CONTROL_MODE_AUTO);
        if(manual&&supportsManual()){
            b.set(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_OFF);
            b.set(CaptureRequest.SENSOR_SENSITIVITY,info.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE).clamp(iso));
            b.set(CaptureRequest.SENSOR_EXPOSURE_TIME,info.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE).clamp(shutterNs));
        }else b.set(CaptureRequest.CONTROL_AE_MODE,torch?CaptureRequest.CONTROL_AE_MODE_ON:flash);
        int[] modes=info.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
        if(modes!=null)for(int mode:modes)if(mode==CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE){
            b.set(CaptureRequest.CONTROL_AF_MODE,mode);break;}
    }
    void update(){
        if(session==null)return;
        try{config(preview);session.setRepeatingRequest(preview.build(),focusResult,handler);}
        catch(Exception e){listener.status("当前镜头无法应用这个参数");}
    }
    void focus(float x,float y){
        if(session==null||busy)return;
        try{
            Rect c=crop();if(front)x=1-x;
            Integer angle=info.get(CameraCharacteristics.SENSOR_ORIENTATION);
            float u=x,v=y;
            if(angle==90){u=y;v=1-x;}else if(angle==270){u=1-y;v=x;}else if(angle==180){u=1-x;v=1-y;}
            int room=Math.max(1,Math.min(c.width(),c.height())/16);
            int px=c.left+room+(int)(u*(c.width()-2*room)),py=c.top+room+(int)(v*(c.height()-2*room));
            MeteringRectangle[] area={new MeteringRectangle(px-room,py-room,room*2,room*2,900)};
            if(info.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF)>0)preview.set(CaptureRequest.CONTROL_AF_REGIONS,area);
            if(info.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE)>0)preview.set(CaptureRequest.CONTROL_AE_REGIONS,area);
            preview.set(CaptureRequest.CONTROL_AF_TRIGGER,CaptureRequest.CONTROL_AF_TRIGGER_START);
            session.capture(preview.build(),null,handler);
            preview.set(CaptureRequest.CONTROL_AF_TRIGGER,CaptureRequest.CONTROL_AF_TRIGGER_IDLE);update();
        }catch(Exception e){listener.status("此镜头无法在指定位置对焦");}
    }
    void capture(){
        if(session==null||busy){listener.status("镜头尚未就绪");return;}
        busy=true;
        if(!supports(info.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES),CaptureRequest.CONTROL_AF_MODE_AUTO)){
            takePicture();return;
        }
        try{
            waitingFocus=true;int attempt=++focusAttempt;
            listener.status("正在对焦，请保持稳定");
            preview.set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_AUTO);
            preview.set(CaptureRequest.CONTROL_AF_TRIGGER,CaptureRequest.CONTROL_AF_TRIGGER_START);
            session.capture(preview.build(),focusResult,handler);
            preview.set(CaptureRequest.CONTROL_AF_TRIGGER,CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
            session.setRepeatingRequest(preview.build(),focusResult,handler);
            handler.postDelayed(()->{if(waitingFocus&&attempt==focusAttempt)abortFocus("对焦超时，请换一个清晰的目标重试");},2500);
        }catch(Exception e){abortFocus("无法启动对焦，请重试");}
    }
    void resumeFocus(){
        if(session==null||preview==null)return;
        try{
            preview.set(CaptureRequest.CONTROL_AF_TRIGGER,CaptureRequest.CONTROL_AF_TRIGGER_CANCEL);
            session.capture(preview.build(),null,handler);
            preview.set(CaptureRequest.CONTROL_AF_TRIGGER,CaptureRequest.CONTROL_AF_TRIGGER_IDLE);update();
        }catch(Exception ignored){}
    }
    void abortFocus(String message){
        waitingFocus=false;busy=false;focusAttempt++;resumeFocus();listener.status(message);
    }
    void takePicture(){
        if(session==null)return;
        try{
            busy=true;CaptureRequest.Builder b=device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            config(b);b.addTarget(reader.getSurface());
            b.set(CaptureRequest.CONTROL_AF_MODE,preview.get(CaptureRequest.CONTROL_AF_MODE));
            b.set(CaptureRequest.JPEG_QUALITY,(byte)97);
            b.set(CaptureRequest.CONTROL_AF_REGIONS,preview.get(CaptureRequest.CONTROL_AF_REGIONS));
            b.set(CaptureRequest.CONTROL_AE_REGIONS,preview.get(CaptureRequest.CONTROL_AE_REGIONS));
            int sensor=info.get(CameraCharacteristics.SENSOR_ORIENTATION);
            shotRotation=rotation;
            b.set(CaptureRequest.JPEG_ORIENTATION,(sensor+(front?-rotation:rotation)+360)%360);
            if(Build.VERSION.SDK_INT>=31&&!front&&high!=null&&high.maximumMode){
                b.set(CaptureRequest.SENSOR_PIXEL_MODE,CaptureRequest.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION);
                b.set(CaptureRequest.SCALER_CROP_REGION,null);b.set(CaptureRequest.CONTROL_AF_REGIONS,null);b.set(CaptureRequest.CONTROL_AE_REGIONS,null);
            }
            session.capture(b.build(),null,handler);int id=generation;
            handler.postDelayed(()->{if(id==generation&&busy)abortFocus("拍摄超时，请重试");},5000);
        }catch(Exception e){abortFocus("拍摄失败，请重试");}
    }
    public void onSurfaceTextureAvailable(SurfaceTexture t,int w,int h){if(active)open();}
    public void onSurfaceTextureSizeChanged(SurfaceTexture t,int w,int h){transform();}
    public boolean onSurfaceTextureDestroyed(SurfaceTexture t){close();return true;}
    public void onSurfaceTextureUpdated(SurfaceTexture t){}
}
