package studio.luma.camera;

import android.content.Context;
import android.graphics.*;
import android.hardware.*;

final class CameraLevel implements SensorEventListener {
    private final Studio studio;
    private final SensorManager sensors;
    private final Sensor sensor;
    private boolean enabled,valid;
    private float degrees;
    CameraLevel(Studio studio){
        this.studio=studio;sensors=(SensorManager)studio.getSystemService(Context.SENSOR_SERVICE);
        Sensor gravity=sensors.getDefaultSensor(Sensor.TYPE_GRAVITY);
        sensor=gravity!=null?gravity:sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
    }
    void toggle(){
        if(sensor==null){studio.toast("此设备未提供重力或加速度传感器");return;}
        enabled=!enabled;refresh();studio.toast(enabled?"水平仪已开启":"水平仪已关闭");
    }
    void refresh(){
        sensors.unregisterListener(this);valid=false;
        if(enabled&&studio.live&&studio.resumed)sensors.registerListener(this,sensor,SensorManager.SENSOR_DELAY_UI);
        if(studio.guides!=null)studio.guides.invalidate();
    }
    public void onAccuracyChanged(Sensor s,int accuracy){}
    public void onSensorChanged(SensorEvent e){
        float x=e.values[0],y=e.values[1];
        valid=x*x+y*y>12;
        degrees=(float)Math.toDegrees(Math.atan2(-x,y));
        if(studio.guides!=null)studio.guides.invalidate();
    }
    void draw(Canvas c,Paint p,int w,int h){
        if(!enabled||!valid)return;
        c.save();c.translate(w*.5f,h*.58f);float radius=studio.d(36);
        p.setStrokeWidth(studio.d(2));p.setColor(0xccffffff);c.drawLine(-radius,0,radius,0,p);
        c.rotate(degrees);p.setColor(Math.abs(degrees)<2?Studio.LIME:0xffffbc6c);
        c.drawLine(-radius*.7f,0,radius*.7f,0,p);c.restore();
    }
}
