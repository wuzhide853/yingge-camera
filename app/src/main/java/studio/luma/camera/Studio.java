package studio.luma.camera;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.util.Range;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

public class Studio extends Activity implements Lens.Listener {
    static final int BG=0xff111512,PANEL=0xff232923,INK=0xfff3f3e9,MUTED=0xffb2b9aa,LIME=0xffd9ed9d;
    static final int PHOTO=11,REFERENCE=12,DOCUMENT=13,VIDEO=14;
    final Handler ui=new Handler(Looper.getMainLooper());
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    final ArrayList<Look> looks=Look.library();
    final int builtins=looks.size();
    int selected,strength=100,turns,aspect,stamp,timer,ticket,analysisEpoch,photoQuality=1;
    int[] adjust=new int[Finish.COUNT];
    SceneGuide scene;PresetShelf shelf;String place="",weather="";
    ImageLab lab;CameraLevel level;ImageView labFrame;int liveVersion;boolean labBusy;
    final ArrayList<byte[]> nightFrames=new ArrayList<>();boolean night;
    Clip clip;long clipStart;boolean ending;AlertDialog clipPanel;File pendingMovie;
    final ExecutorService previews=Executors.newSingleThreadExecutor();
    volatile int renderVersion;
    boolean mirror,live,resumed,grid=true,coach=true,analyzing,loading,saving,front,timing;
    byte[] cameraJpeg;
    PhotoShelf photoShelf;
    File editingSource;
    String restoreRecipe,lastEdit;
    long restoreTime;
    final ArrayDeque<String> undoEdits=new ArrayDeque<>(),redoEdits=new ArrayDeque<>();
    boolean historyRestore,draggingEdit,quickCapture;
    TextView undoButton,redoButton,sizeNote,recentButton,moreToolsButton;
    PostPhoto postPhoto;
    int captureWidth,captureHeight;
    HighLens highLens;
    Composition.Analyzer composer;
    Composition proposal;
    final Composition.Stabilizer stableBoxes=new Composition.Stabilizer();
    final AimGuide aim=new AimGuide();
    boolean motionGuide;
    SensorManager motion;
    Composition.Direction direction;
    FrameReview review;
    ToneReview tones;
    boolean wholeFrame;
    TextView fullButton,focusButton,visionButton;
    CompositionPanel panel;
    View cameraHeader,cameraTools;
    LinearLayout cameraActions;
    LinearLayout colorCards,visionRow;
    final ExecutorService visionWorker=Executors.newSingleThreadExecutor();
    Future<?> visionTask;
    LocalVision vision;
    TextView visionAnswer;
    ImageView snapshot;
    String intentText="";
    boolean visionBusy;
    int visionEpoch;
    boolean requestingGuide;
    String currentAdvice="",pendingAdvice="";
    static final String CHECK_SUBJECT="主体位置待确认 · 可长按重选";
    TextView guideButton;
    RectF accepted,photoCrop,initialCrop;
    boolean composing,pinned;
    TextView acceptButton,colorReason;
    TextView[] recommendations=new TextView[3];
    int[] suggested={0,10,7};
    Bitmap thumbnail;long lastCards;
    String signature="";long photoTime;
    LinearLayout root,filters,dock;
    String openTool="";
    TextView dockButton;FrameLayout stage,liveLayer;TextureView texture;Overlay guides;Lens lens;
    TextView hint,zoomLabel,gridLabel,coachLabel,delayLabel,torchLabel;
    ImageView image;Bitmap original,small,shown; Uri recent;
    OrientationEventListener orientation;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);composer=new Composition.Analyzer(this);scene=new SceneGuide(this);shelf=new PresetShelf(this);lab=new ImageLab(this);level=new CameraLevel(this);
        try{JSONArray a=new JSONArray(getPreferences(0).getString("looks","[]"));
            for(int i=0;i<a.length();i++)looks.add(Look.read(a.getJSONObject(i)));
        }catch(JSONException ignored){}
        signature=getPreferences(0).getString("signature","");
        photoQuality=Math.max(0,Math.min(2,getPreferences(0).getInt("photoQuality",1)));
        orientation=new OrientationEventListener(this){public void onOrientationChanged(int angle){
            if(angle>=0&&lens!=null)lens.rotation=((angle+45)/90*90)%360;
        }};
        photoShelf=new PhotoShelf(this);quickCapture=getPreferences(0).getBoolean("quickCapture",false);
        cameraPage();
    }
    @Override protected void onResume(){super.onResume();resumed=true;level.refresh();orientation.enable();activate();}
    @Override protected void onPause(){if(!live)persistDraft();resumed=false;stopGuidance();level.refresh();liveVersion++;ui.removeCallbacks(sampleEffect);orientation.disable();ticket++;timing=false;analysisEpoch++;
        if(clip!=null&&!ending)endMovie(false);night=false;nightFrames.clear();ui.removeCallbacks(observe);if(lens!=null)lens.stop();super.onPause();}
    @Override protected void onDestroy(){ui.removeCallbacksAndMessages(null);renderVersion++;previews.shutdownNow();visionWorker.shutdownNow();worker.execute(()->{composer.close();scene.close();lab.close();});worker.shutdown();super.onDestroy();}
    int d(float value){return Math.round(getResources().getDisplayMetrics().density*value);}
    GradientDrawable shape(int color,int radius){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(d(radius));return g;}
    TextView label(String s,int sp,int color){TextView t=new TextView(this);t.setText(s);t.setTextColor(color);t.setTextSize(sp);t.setGravity(17);return t;}
    TextView control(String s,Runnable click){TextView t=label(s,14,INK);t.setSingleLine(true);t.setGravity(17);
        t.setPadding(d(12),0,d(12),0);t.setMinHeight(d(48));CameraUi.skin(this,t,false);t.setOnClickListener(v->click.run());t.setFocusable(true);CameraUi.accessibleButton(t);return t;}
    LinearLayout row(){LinearLayout r=new LinearLayout(this);r.setGravity(17);return r;}
    void add(LinearLayout r,View v){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,-2);p.setMargins(d(3),d(2),d(3),d(2));r.addView(v,p);}
    void toolbar(LinearLayout actions){
        CameraUi.toolbar(this,actions);
    }
    void addScrollingRow(LinearLayout bar,LinearLayout items){
        HorizontalScrollView scroll=new HorizontalScrollView(this);scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(items);bar.addView(scroll,new LinearLayout.LayoutParams(0,-2,1));
    }
    void base(){
        openTool="";filters=null;dockButton=null;panel=null;moreToolsButton=null;
        root=new LinearLayout(this);root.setOrientation(1);root.setBackgroundColor(BG);setContentView(root);
        root.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;});
        getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);root.requestApplyInsets();
    }
    void header(String title,String action,Runnable click){
        LinearLayout bar=row();bar.setPadding(d(16),d(3),d(12),d(3));TextView name=label(title,18,INK);
        name.setGravity(19);name.setTypeface(Typeface.create("sans-serif-medium",0));bar.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        TextView primary=control(action,click);if(!live)CameraUi.skin(this,primary,true);add(bar,primary);root.addView(bar);
    }
    void cameraPage(){
        stopGuidance();live=true;composing=pinned=false;stableBoxes.reset();proposal=null;accepted=photoCrop=initialCrop=null;scene.reset();base();header("映格  /  相机","导入照片",()->pick(PHOTO));
        cameraHeader=root.getChildAt(0);
        stage=new FrameLayout(this);stage.setBackgroundColor(0xff080a08);root.addView(stage,new LinearLayout.LayoutParams(-1,0,1));
        liveLayer=new FrameLayout(this);texture=new TextureView(this);liveLayer.addView(texture);
        labFrame=new ImageView(this);labFrame.setScaleType(ImageView.ScaleType.FIT_XY);liveLayer.addView(labFrame);
        stage.addView(liveLayer,new FrameLayout.LayoutParams(-1,-1,17));
        guides=new Overlay();stage.addView(guides,new FrameLayout.LayoutParams(-1,-1,17));
        stage.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int w=Math.min(r-l,(b-t)*3/4),h=w*4/3;if(w<=0)return;
            for(View item:new View[]{liveLayer,guides}){
                FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)item.getLayoutParams();
                if(p.width!=w||p.height!=h){p.width=w;p.height=h;item.setLayoutParams(p);if(accepted!=null)item.post(this::transformCrop);}
            }
        });
        hint=label("正在打开镜头",13,INK);hint.setPadding(d(12),d(6),d(12),d(6));hint.setBackground(shape(0xc5252c25,12));
        FrameLayout.LayoutParams badge=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);badge.topMargin=d(12);stage.addView(hint,badge);
        lens=new Lens(this,texture,this);lens.front=front;lens.high=highLens;lens.photoPixels=PhotoSize.LIMITS[photoQuality];
        ScaleGestureDetector pinch=new ScaleGestureDetector(this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            public boolean onScale(ScaleGestureDetector g){setZoom(lens.zoom*g.getScaleFactor());return true;}
        });
        GestureDetector tap=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
            public boolean onDown(android.view.MotionEvent e){return true;}
            public void onLongPress(MotionEvent e){
                if(!composing||lens.busy||timing||loading)return;
                float x=e.getX()/guides.getWidth(),y=e.getY()/guides.getHeight();
                if(accepted!=null){x=accepted.left+x*accepted.width();y=accepted.top+y*accepted.height();}
                clearComposition();pinned=true;scene.select(x,y);status("正在寻找所选主体");refreshAnalysis();
            }
            public boolean onSingleTapUp(android.view.MotionEvent e){
                float x=e.getX()/guides.getWidth(),y=e.getY()/guides.getHeight();
                if(accepted!=null){x=accepted.left+x*accepted.width();y=accepted.top+y*accepted.height();}
                if(!composing)scene.select(x,y);lens.focus(x,y);
                guides.fx=e.getX();guides.fy=e.getY();guides.invalidate();guides.postDelayed(()->{guides.fx=-1;guides.invalidate();},900);return true;}
        });
        guides.setOnTouchListener((v,e)->{pinch.onTouchEvent(e);tap.onTouchEvent(e);return true;});
        createDock();
        LinearLayout quick=row();tool(quick,"AI 构图",this::compositionMenu);tool(quick,"调色盘",this::palette);add(quick,control("高像素",this::highMenu));tool(quick,"专业拍摄",this::professional);tool(quick,"影像实验室",this::labMenu);coachLabel=control(coach?"AI 指导 · 开":"AI 指导 · 关",()->{
            coach=!coach;coachLabel.setText(coach?"AI 指导 · 开":"AI 指导 · 关");analysisEpoch++;if(lens.session!=null)hint.setText(coach?"正在观察画面":"构图指导已关闭");});
        gridLabel=control(grid?"九宫格 · 开":"九宫格 · 关",()->{grid=!grid;gridLabel.setText(grid?"九宫格 · 开":"九宫格 · 关");guides.invalidate();});
        delayLabel=control(timer==0?"定时":timer+" 秒",()->{timer=timer==0?3:timer==3?10:0;delayLabel.setText(timer==0?"定时":timer+" 秒");});
        torchLabel=control("补光",()->{if(!lens.hasTorch()){toast("此镜头没有补光灯");return;}if(openTool.equals("专业拍摄"))closeDock();lens.torch=!lens.torch;lens.update();torchLabel.setText(lens.torch?"补光 · 开":"补光");});
        for(View v:new View[]{coachLabel,control("水平仪",level::toggle),control("三帧夜景",this::nightShot),control("短片",this::movie),gridLabel,delayLabel,torchLabel,control("系统录像",this::video)})add(quick,v);
        add(quick,control("照片像素",this::photoSize));
        TextView fast=control(quickCapture?"快速拍摄 · 开":"快速拍摄 · 关",()->{});
        fast.setOnClickListener(v->{quickCapture=!quickCapture;getPreferences(0).edit().putBoolean("quickCapture",quickCapture).apply();fast.setText(quickCapture?"快速拍摄 · 开":"快速拍摄 · 关");toast(quickCapture?"原片保存在本机最近照片，拍完继续取景":"拍完进入暗房");});
        add(quick,fast);add(quick,control("继续编辑",this::resumeDraft));
        toolbar(quick);
        cameraTools=root.getChildAt(root.getChildCount()-1);
        LinearLayout actions=cameraActions=row();actions.setPadding(d(20),d(6),d(20),d(10));
        zoomLabel=control(highLens!=null&&!front?highLens.name():"1.0×",()->{if(!front&&highLens!=null)highMenu();else setZoom(lens.zoom<1.9f?2:lens.zoom<2.9f?3:1);});
        zoomLabel.setContentDescription("镜头倍率，点击切换");
        FrameLayout.LayoutParams zp=new FrameLayout.LayoutParams(d(68),d(48),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);zp.bottomMargin=d(8);stage.addView(zoomLabel,zp);
        recentButton=control("最近照片",this::recentPhotos);CameraUi.equal(this,actions,recentButton);
        TextView shutter=control("拍摄",this::snap);CameraUi.shutter(this,shutter);
        LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(d(72),d(72));sp.setMargins(d(22),0,d(22),0);actions.addView(shutter,sp);
        CameraUi.equal(this,actions,control("翻转镜头",()->{if(loading)return;closeDock();ticket++;timing=false;front=!front;highLens=null;lens.high=null;lens.front=front;lens.zoom=1;lens.ev=0;lens.torch=false;
            scene.reset();lens.resetPro();zoomLabel.setText("1.0×");torchLabel.setText("补光");if(lens.active)lens.open();else activate();}));
        root.addView(actions);level.refresh();applyLook();activate();
    }
    void highMenu(){
        if(front){toast("请先切换到后置镜头");return;}
        if(loading||night||timing||clip!=null||lens.busy)return;
        try{
            List<HighLens> lenses=HighLens.available(lens.manager);
            String[] names=new String[lenses.size()+1];names[0]="普通拍照";
            for(int i=0;i<lenses.size();i++){
                HighLens item=lenses.get(i);names[i+1]=item.name()+"  ·  "+item.jpeg.getWidth()+" × "+item.jpeg.getHeight();
            }
            new AlertDialog.Builder(this).setTitle("高像素 · 镜头可用原片尺寸").setItems(names,(dialog,n)->{
                closeDock();highLens=n==0?null:lenses.get(n-1);lens.high=highLens;lens.zoom=1;lens.ev=0;lens.torch=false;lens.resetPro();scene.reset();
                torchLabel.setText("补光");zoomLabel.setText(n==0?"1.0×":highLens.name());if(lens.active)lens.open();else activate();
            }).setNegativeButton("取消",null).show();
        }catch(Exception e){toast("无法读取镜头能力，请检查相机权限");}
    }
    void photoSize(){
        if(loading||saving||night||timing||clip!=null||lens.busy){toast("请等待当前操作完成");return;}
        new AlertDialog.Builder(this).setTitle("照片像素 · 下次拍摄或导入生效")
            .setSingleChoiceItems(PhotoSize.NAMES,photoQuality,(dialog,n)->{
                closeDock();highLens=null;lens.high=null;zoomLabel.setText("1.0×");photoQuality=n;getPreferences(0).edit().putInt("photoQuality",n).apply();
                lens.photoPixels=PhotoSize.LIMITS[n];if(lens.active)lens.open();dialog.dismiss();
                toast("实际像素受镜头、原图与内存限制");
            }).setNegativeButton("取消",null).show();
    }
    void activate(){if(!live||!resumed||lens==null)return;
        scheduleEffect();
        if(checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED){lens.start();}
        else if(!getPreferences(0).getBoolean("asked",false)){askCamera();}
        else {hint.setText("点此授权相机，或从相册导入");hint.setOnClickListener(v->askCamera());}
        ui.removeCallbacks(observe);ui.postDelayed(observe,1100);
    }
    void askCamera(){getPreferences(0).edit().putBoolean("asked",true).apply();requestPermissions(new String[]{Manifest.permission.CAMERA},1);}
    public void onRequestPermissionsResult(int code,String[] perms,int[] results){super.onRequestPermissionsResult(code,perms,results);
        if(code==31&&live){if(results.length>0&&results[0]==0)ui.post(()->startMovie(true));else toast("可以选择无声短片");}
        if(code==1&&live){activate();if(results.length>0&&results[0]!=0)toast("可以继续导入照片，也可在系统设置中开启相机权限");}}
    public void ready(){clearComposition();hint.setOnClickListener(null);status(coach?"正在观察画面":"轻点画面对焦");}
    public void status(String s){if(live){if(!s.contentEquals(hint.getText()))hint.setText(s);guides.invalidate();}}
    void setZoom(float z){if(lens.session==null||(!front&&highLens!=null))return;if(composing)clearComposition();lens.zoom=Math.max(1,Math.min(lens.maxZoom(),z));lens.update();
        zoomLabel.setText(String.format(Locale.ROOT,"%.1f×",lens.zoom));
        if(panel!=null)panel.zoom.setText(zoomLabel.getText());}
    void setManual(boolean manual){
        lens.manual=manual;
        if(manual){lens.hdr=false;lens.flash=CaptureRequest.CONTROL_AE_MODE_ON;}
        lens.update();
    }
    void professional(){
        if(lens.session==null){toast("请等待镜头就绪");return;}
        ArrayList<String> tabs=new ArrayList<>();
        if(lens.supportsManual())Collections.addAll(tabs,"曝光模式","ISO","快门");
        Range<Integer> ev=lens.info.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
        if(ev!=null&&!ev.getLower().equals(ev.getUpper()))tabs.add("曝光补偿");
        if(lens.info.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES)!=null)tabs.add("白平衡");
        if(Lens.supports(lens.info.get(CameraCharacteristics.CONTROL_AVAILABLE_SCENE_MODES),CaptureRequest.CONTROL_SCENE_MODE_HDR))tabs.add("HDR");
        if(lens.hasTorch()&&Lens.supports(lens.info.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES),CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH))tabs.add("自动闪光");
        if(tabs.isEmpty()){dock.addView(label("此镜头使用自动曝光",14,MUTED));return;}
        parameters(tabs.toArray(new String[0]),(box,index)->proControl(box,tabs.get(index)));
    }
    void proControl(LinearLayout box,String name){
        if(lens.info==null)return;
        switch(name){
            case "曝光模式":
                options(box,new String[]{"自动曝光","手动曝光"},lens.manual?1:0,n->setManual(n==1));break;
            case "ISO":{
                Range<Integer> r=lens.info.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
                dial(box,"ISO",r.getLower(),r.getUpper(),r.clamp(lens.iso),n->String.valueOf(n),n->{lens.iso=n;setManual(true);});break;
            }
            case "快门":{
                Range<Long> range=lens.info.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
                ArrayList<Integer> speeds=new ArrayList<>();
                for(int speed:new int[]{4000,2000,1000,500,250,125,100,60,50,30,15,8,4,2,1})
                    if(range.contains(1000000000L/speed))speeds.add(speed);
                if(speeds.isEmpty()){box.addView(label("此镜头没有可选快门档位",14,MUTED));break;}
                int initial=0;
                for(int i=1;i<speeds.size();i++)if(Math.abs(lens.shutterNs-1000000000L/speeds.get(i))<Math.abs(lens.shutterNs-1000000000L/speeds.get(initial)))initial=i;
                dial(box,"快门",0,speeds.size()-1,initial,n->speeds.get(n)==1?"1 秒":"1/"+speeds.get(n)+" 秒",
                    n->{lens.shutterNs=1000000000L/speeds.get(n);setManual(true);});break;
            }
            case "曝光补偿":{
                if(lens.manual){box.addView(label("切换到自动曝光后可调节",14,MUTED));break;}
                Range<Integer> r=lens.info.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
                float step=lens.info.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP).floatValue();
                dial(box,name,r.getLower(),r.getUpper(),lens.ev,n->String.format(Locale.ROOT,"%+.1f EV",n*step),n->{lens.ev=n;lens.update();});break;
            }
            case "白平衡":{
                int[] modes=lens.info.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES);
                String[] white={"自动","白炽灯","荧光灯","暖荧光灯","日光","阴天","暮光","阴影"};
                ArrayList<String> names=new ArrayList<>();ArrayList<Integer> ids=new ArrayList<>();
                for(int i=1;i<=white.length;i++)if(Lens.supports(modes,i)){names.add(white[i-1]);ids.add(i);}
                options(box,names.toArray(new String[0]),ids.indexOf(lens.wb),n->{lens.wb=ids.get(n);lens.update();});break;
            }
            default:{
                boolean hdr=name.equals("HDR");
                if(lens.manual||(!hdr&&lens.torch)){box.addView(label(lens.manual?"切换到自动曝光后可调节":"关闭补光后可调节",14,MUTED));break;}
                boolean on=hdr?lens.hdr:lens.flash==CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH;
                options(box,new String[]{"关闭","开启"},on?1:0,n->{
                    if(hdr)lens.hdr=n==1;else lens.flash=n==1?CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH:CaptureRequest.CONTROL_AE_MODE_ON;
                    lens.update();
                });
            }
        }
    }
    void nightShot(){if(composing){composing=false;clearComposition();closeDock();}if(loading||night||timing||lens.busy||lens.session==null)return;
        night=true;nightFrames.clear();int token=++ticket;status("夜景 1/3 · 请保持相机稳定");lens.capture();
        ui.postDelayed(()->{if(night&&ticket==token){night=false;nightFrames.clear();status("夜景超时，请重试");}},12000);
    }
    void snap(){if(loading||night||timing||lens.busy)return;if(lens.session==null){activate();return;}
        int token=++ticket;timing=true;count(timer,token);}
    void count(int left,int token){if(token!=ticket||!live||!resumed)return;if(left==0){timing=false;lens.capture();return;}
        status(left+" 秒后拍摄");ui.postDelayed(()->count(left-1,token),1000);}
    final Runnable observe=new Runnable(){public void run(){
        if(!live||!resumed)return;
        if((coach||composing)&&!analyzing&&accepted==null&&!timing&&!night&&clip==null&&!loading&&lens.session!=null&&texture.isAvailable()){
            Bitmap frame=texture.getBitmap(240,320);if(frame!=null){
                analyzing=true;int epoch=analysisEpoch;boolean ai=composing,lock=pinned,tracking=aim.active;Composition prior=proposal;
                boolean plan=requestingGuide,sensor=motionGuide;
                PointF expected=tracking?guidedAnchor():null;
                int rotation=lens.rotation;
                FrameReview checking=review;
                RectF testFrame=tracking?displayedCrop():null;
                boolean refreshTones=tones==null||plan||SystemClock.uptimeMillis()-lastCards>2300;
                int[] output=PhotoSize.decode(lens.reader.getWidth(),lens.reader.getHeight(),
                        Long.MAX_VALUE,Runtime.getRuntime().maxMemory());
                float floor=Math.min(1,2560f/Math.max(output[0],output[1]));
                worker.execute(()->{
                    String s,advice=CHECK_SUBJECT;Composition result=null;Bitmap thumb=null;
                    FrameReview comparison=null;
                    ToneReview colors=null;
                    try{s=sensor?"":scene.analyze(frame);
                        if(tracking){
                            PointF location=sensor?expected:scene.tracked;
                            if(location!=null&&location.x>=0&&location.x<=1&&location.y>=0&&location.y<=1){
                                thumb=Bitmap.createScaledBitmap(frame,72,96,true);
                                if(!prior.detected&&lock){
                                    RectF area=Composition.window(location.x,location.y,.23f);
                                    advice=checking.check(thumb,area,testFrame,prior.advice(thumb,location));
                                }else{
                                    Composition observed=composer.analyze(frame,lock?location:null,prior,floor,s,rotation);
                                    PointF center=new PointF(prior.subject.centerX()+location.x-checking.direction.anchor.x,
                                            prior.subject.centerY()+location.y-checking.direction.anchor.y);
                                    if(observed.stillPresent(prior,center))
                                        advice=checking.check(thumb,observed.subject,testFrame,observed.advice(thumb,lock?location:null));
                                }
                                if(refreshTones)colors=new ToneReview(thumb,testFrame);
                            }
                        }else if(ai&&(!lock||scene.tracked!=null)){
                            PointF selected=lock?scene.tracked:null;
                            result=composer.analyze(frame,selected,plan?null:prior,floor,s,rotation);
                            thumb=Bitmap.createScaledBitmap(frame,72,96,true);
                            advice=result.advice(thumb,selected);
                            RectF colorFrame=result.crop;
                            if(plan&&(!lock||scene.matched)){
                                Composition.Direction suggestion=result.direction(thumb,selected,rotation);
                                if(suggestion!=null){
                                    comparison=new FrameReview(result,suggestion,thumb,floor);
                                    colorFrame=comparison.preferFull?comparison.full:comparison.focused;
                                    advice=comparison.check(thumb,result.subject,colorFrame,advice);
                                }
                            }
                            if(refreshTones)colors=new ToneReview(thumb,colorFrame);
                        }
                    }catch(RuntimeException e){android.util.Log.w("LumaVision","Frame analysis failed",e);s="画面分析暂不可用";}finally{frame.recycle();}
                    final String tip=s;final Composition next=result;final Bitmap sample=thumb;
                    final PointF match=scene.matched?scene.tracked:null;
                    final FrameReview choices=comparison;
                    final ToneReview tested=colors;
                    final String observation=advice;
                    ui.post(()->{analyzing=false;if(!live||!resumed||timing||loading||epoch!=analysisEpoch||lens.session==null)return;
                        if(tested!=null){tones=tested;lastCards=SystemClock.uptimeMillis();}
                        if(tracking){
                            if(!sensor)aim.track(match==null?Float.NaN:match.x,match==null?Float.NaN:match.y,SystemClock.uptimeMillis());
                            confirmAdvice(observation);
                            if(tested!=null){
                                thumbnail=sample;updateRecommendations();
                            }
                            return;
                        }
                        if(plan&&requestingGuide){
                            requestingGuide=false;
                            stableBoxes.reset();
                            proposal=next;thumbnail=sample;
                            currentAdvice=pendingAdvice=observation;
                            if(choices!=null){
                                review=choices;wholeFrame=review.preferFull;
                                startGuidance(review.direction);
                            }
                            else{
                                String message=lock?"主体跟踪不稳 · 请长按重选":"未找到明确主体 · 请长按指定";
                                status(message);toast(message);
                            }
                            updateRecommendations();
                            return;
                        }
                        if(ai&&composing){if(accepted==null){Composition stable=stableBoxes.offer(next);
                            boolean changed=(proposal==null)!=(stable==null)||proposal!=null&&stable!=null&&(proposal.first!=stable.first||proposal.second!=stable.second);
                            proposal=stable;thumbnail=sample;guides.invalidate();
                            if(changed||tested!=null)updateRecommendations();
                            else if(panel!=null)panel.summary();
                            confirmAdvice(observation);
                            status(stable==null?(pinned?"请长按重新指定主体":"正在确认构图"):currentAdvice);}
                        }else if(coach)status(tip);
                    });});
            }
        }
        ui.postDelayed(this,aim.active?(motionGuide?800:180):composing?550:1350);
    }};
    PointF guidedAnchor(){
        return new PointF(direction.anchor.x+aim.x-direction.aim.x,
                direction.anchor.y+aim.y-direction.aim.y);
    }
    void confirmAdvice(String next){
        if(!next.equals(currentAdvice)&&(currentAdvice.isEmpty()||next.equals(pendingAdvice))){
            currentAdvice=next;
            if(aim.active)updateReason();
        }
        pendingAdvice=next;
    }
    class Overlay extends View{
        final GuideReticle reticle=new GuideReticle(getResources().getDisplayMetrics().density);
        Paint p=new Paint(1);float fx=-1,fy;Overlay(){super(Studio.this);}
        protected void onDraw(Canvas c){int w=getWidth(),h=getHeight();level.draw(c,p,w,h);p.setStrokeWidth(d(1));
            if(composing&&accepted==null&&(requestingGuide||proposal==null&&analyzing)){
                CompositionPanel.scan(c,p,w,h,getResources().getDisplayMetrics().density);
                postInvalidateDelayed(40);
            }
            if(composing&&accepted==null&&proposal!=null){
                drawProposal(c,p,w,h);
                if(aim.active)reticle.draw(c,aim,w,h,!CHECK_SUBJECT.equals(currentAdvice));
            }
            if(grid&&!composing){p.setColor(0x69ffffff);for(int i=1;i<3;i++){c.drawLine(w*i/3f,0,w*i/3f,h,p);c.drawLine(0,h*i/3f,w,h*i/3f,p);}}
            PointF tracked=scene.tracked;
            if(!composing&&coach&&tracked!=null){float x=w*tracked.x,y=h*tracked.y,r=d(15);
                p.setStyle(Paint.Style.STROKE);p.setColor(LIME);c.drawRoundRect(x-r,y-r,x+r,y+r,d(4),d(4),p);p.setStyle(Paint.Style.FILL);}
            if(fx>=0){p.setStyle(Paint.Style.STROKE);p.setColor(LIME);c.drawCircle(fx,fy,d(21),p);p.setStyle(Paint.Style.FILL);}
        }
    }
    void refreshAnalysis(){ui.removeCallbacks(observe);ui.post(observe);}
    void clearComposition(){
        analysisEpoch++;stopGuidance();pinned=false;stableBoxes.reset();if(guides!=null)guides.setContentDescription(null);proposal=null;accepted=null;thumbnail=null;scene.reset();transformCrop();
        if("AI 构图".equals(openTool))updateRecommendations();
    }
    void transformCrop(){
        if(texture==null)return;
        RectF r=accepted==null?new RectF(0,0,1,1):accepted;
        for(View v:new View[]{texture,labFrame}){
            v.setPivotX(0);v.setPivotY(0);v.setScaleX(1/r.width());v.setScaleY(1/r.height());
            v.setTranslationX(-r.left*v.getWidth()/r.width());v.setTranslationY(-r.top*v.getHeight()/r.height());
        }
        guides.invalidate();
    }
    RectF displayedCrop(){
        return aim.active?review.window(wholeFrame,aim.x,aim.y):proposal.crop;
    }
    void drawProposal(Canvas canvas,Paint paint,int w,int h){
        RectF area=displayedCrop();RectF box=new RectF(area.left*w,area.top*h,area.right*w,area.bottom*h);
        CompositionPanel.frame(canvas,paint,box,getResources().getDisplayMetrics().density,true);
        RectF target=aim.active?null:proposal.subject;
        if(target!=null)CompositionPanel.frame(canvas,paint,new RectF(target.left*w,target.top*h,target.right*w,target.bottom*h),getResources().getDisplayMetrics().density,false);
        paint.setStyle(Paint.Style.FILL);
    }
    final SensorEventListener rotationGuide=new SensorEventListener(){
        final float[] rotation=new float[9];
        public void onAccuracyChanged(Sensor sensor,int accuracy){}
        public void onSensorChanged(SensorEvent event){
            if(!motionGuide)return;
            SensorManager.getRotationMatrixFromVector(rotation,event.values);
            aim.rotation(rotation,SystemClock.uptimeMillis());
        }
    };
    final Runnable animateGuide=new Runnable(){
        public void run(){
            if(!aim.active)return;
            long now=SystemClock.uptimeMillis();
            AimGuide.Feedback feedback=aim.advance(now);
            if(!timing&&!loading&&!lens.busy){
                if(resumed&&live&&lens.session!=null&&!CHECK_SUBJECT.equals(currentAdvice))guides.reticle.signal(guides,feedback,now);
                String tip;
                if(aim.lost)tip="引导中断 · 长按主体重选";
                else if(aim.outside)tip="目标在画面外 · 请转回";
                else if(!aim.ready())tip="正在锁定方向";
                else if(CHECK_SUBJECT.equals(currentAdvice))tip=CHECK_SUBJECT;
                else if(aim.aligned)tip="方向已对齐 · 可点采用构图";
                else tip="轻转手机，让圆环靠近中央十字";
                status(tip);
            }
            if(acceptButton.isEnabled()!=aim.ready())acceptButton.setEnabled(aim.ready());
            guides.postOnAnimation(this);
        }
    };
    void stopGuidance(){
        closeAnalysis();
        requestingGuide=false;
        review=null;
        if(accepted==null)tones=null;
        currentAdvice=pendingAdvice="";
        if(!aim.active)return;
        guides.removeCallbacks(animateGuide);
        guides.reticle.clear();
        if(motionGuide)motion.unregisterListener(rotationGuide);
        motionGuide=aim.active=false;
        if(pinned&&aim.ready()){
            PointF position=guidedAnchor();
            scene.select(Composition.clamp(position.x,0,1),Composition.clamp(position.y,0,1));
        }else{pinned=false;scene.reset();}
        direction=null;
        if(accepted==null)guides.setContentDescription(null);
    }
    float previewSpan(float aspect){
        android.util.SizeF physical=lens.info.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
        float[] focal=lens.info.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        if(physical==null||focal==null||focal.length==0||focal[0]<=0)return 1f/lens.zoom;
        float shortEdge=Math.min(physical.getWidth(),physical.getHeight());
        float longEdge=Math.max(physical.getWidth(),physical.getHeight());
        return Math.min(shortEdge,longEdge*aspect)/(focal[0]*lens.zoom);
    }
    void toggleGuidance(){
        if(accepted!=null||loading||timing||lens.busy||lens.session==null)return;
        if(aim.active||requestingGuide){
            stopGuidance();
            proposal=null;
            stableBoxes.reset();
            status("正在确认构图");
        }else{
            requestingGuide=true;
            status("正在分析主体和背景");
        }
        analysisEpoch++;updateRecommendations();refreshAnalysis();
    }
    void startGuidance(Composition.Direction suggestion){
        direction=suggestion;
        float aspect=(float)guides.getWidth()/guides.getHeight();
        aim.start(direction.aim.x,direction.aim.y,direction.anchor.x,direction.anchor.y,
                aspect,previewSpan(aspect),front,SystemClock.uptimeMillis());
        motion=(SensorManager)getSystemService(SENSOR_SERVICE);
        Sensor sensor=motion.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        motionGuide=sensor!=null&&motion.registerListener(rotationGuide,sensor,20000,ui);
        if(!motionGuide)scene.select(direction.anchor.x,direction.anchor.y);
        guides.fx=-1;
        guides.setContentDescription(direction.explanation);
        guides.postOnAnimation(animateGuide);
        status("正在锁定方向");
    }
    void compositionMenu(){
        if(!composing){clearComposition();composing=true;refreshAnalysis();}
        acceptButton=control("采用构图",()->{
            if(lens.busy||loading||timing||aim.active&&!aim.ready())return;
            if(accepted!=null){accepted=null;proposal=null;stableBoxes.reset();guides.setContentDescription(null);refreshAnalysis();}
            else if(proposal!=null){accepted=new RectF(displayedCrop());guides.setContentDescription(String.format(Locale.ROOT,"已采用区域 %.4f %.4f %.4f %.4f",accepted.left,accepted.top,accepted.right,accepted.bottom));status("已采用构图 · 按快门拍摄");}
            stopGuidance();analysisEpoch++;transformCrop();updateRecommendations();
        });
        guideButton=control("取景引导",this::toggleGuidance);
        fullButton=control("保留全景",()->compareFrame(true));
        focusButton=control("突出主体",()->compareFrame(false));
        visionButton=control("深入分析",()->{if(visionRow.getVisibility()==View.VISIBLE)panel.show(2);else analyzePhoto();});
        visionButton.setOnLongClickListener(v->{editIntent();return true;});
        colorCards=row();
        for(int i=0;i<3;i++){
            final int index=i;
            TextView chip=control("",()->chooseRecommendation(index));
            recommendations[i]=chip;
            chip.setPadding(d(4),0,d(4),0);
            chip.setTextSize(12);chip.setSingleLine(false);chip.setMaxLines(2);
            LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(0,-1,1);
            layout.setMargins(d(3),0,d(3),0);colorCards.addView(chip,layout);
        }
        visionRow=row();
        visionRow.setVisibility(View.GONE);
        snapshot=new ImageView(this);snapshot.setScaleType(ImageView.ScaleType.FIT_CENTER);
        visionRow.addView(snapshot,new LinearLayout.LayoutParams(d(60),-1));
        ScrollView scroll=new ScrollView(this);visionRow.addView(scroll,new LinearLayout.LayoutParams(0,-1,1));
        visionAnswer=label("",14,INK);visionAnswer.setPadding(d(10),0,d(4),0);
        visionAnswer.setGravity(Gravity.START);scroll.addView(visionAnswer);
        colorReason=label("",12,MUTED);
        panel=new CompositionPanel(this);
        updateRecommendations();
    }
    void compareFrame(boolean whole){
        if(!aim.active||loading||timing||lens.busy||wholeFrame==whole)return;
        wholeFrame=whole;analysisEpoch++;tones=null;
        currentAdvice=pendingAdvice="正在复核选框";
        updateRecommendations();refreshAnalysis();
    }
    void chooseRecommendation(int index){
        int look=suggested[index];
        int power=tones==null?looks.get(look).power:tones.strengths[index];
        chooseLook(look,power);
    }
    void updateReason(){
        if(panel!=null)panel.summary();
    }
    void updateRecommendations(){
        guides.invalidate();
        if(panel==null)return;
        acceptButton.setEnabled(!requestingGuide&&(aim.active?aim.ready():proposal!=null||accepted!=null));acceptButton.setText(accepted!=null?"重新取景":"采用构图");
        guideButton.setEnabled(accepted==null);guideButton.setText(requestingGuide?"取消分析":aim.active?"结束引导":"取景引导");
        fullButton.setVisibility(aim.active?View.VISIBLE:View.GONE);
        focusButton.setVisibility(aim.active&&review.focused!=null?View.VISIBLE:View.GONE);
        visionButton.setEnabled(accepted==null&&!requestingGuide);
        panel.update();
        if(proposal!=null){suggested[1]=proposal.first;suggested[2]=proposal.second;}
        for(int i=0;i<3;i++){
            TextView chip=recommendations[i];if(chip==null)continue;
            if(tones!=null)suggested[i]=tones.looks[i];
            Look look=looks.get(suggested[i]);
            int power=tones==null?look.power:tones.strengths[i];
            chip.setText(i==0||tones==null?look.name:look.name+"\n"+power+"%");
            panel.filter(chip,selected==suggested[i]&&strength==power);
            if(thumbnail!=null){
                android.graphics.drawable.BitmapDrawable icon=new android.graphics.drawable.BitmapDrawable(getResources(),thumbnail);
                icon.setColorFilter(look.filter(power,look.recipe));icon.setBounds(0,0,d(27),d(36));chip.setCompoundDrawablePadding(d(3));chip.setCompoundDrawables(icon,null,null,null);
            }else chip.setCompoundDrawables(null,null,null,null);
        }
    }
    void closeAnalysis(){
        if(postPhoto!=null){postPhoto.close();postPhoto=null;}
        visionEpoch++;
        if(visionTask!=null)visionTask.cancel(true);
        visionTask=null;visionBusy=false;
        if(visionRow!=null&&visionRow.getVisibility()==View.VISIBLE){
            visionRow.setKeepScreenOn(false);
            visionRow.setVisibility(View.GONE);snapshot.setImageDrawable(null);
            if(panel!=null)panel.show(panel.page==2?0:panel.page);
        }
    }
    void editIntent(){
        if(accepted!=null||loading||timing)return;
        LinearLayout choices=new LinearLayout(this);choices.setOrientation(1);choices.setPadding(d(14),d(8),d(14),d(8));
        TextView note=label("选好就分析当前画面，无需输入",13,MUTED);
        choices.addView(note,new LinearLayout.LayoutParams(-1,d(36)));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("这次想怎么拍？")
                .setView(choices).setNegativeButton("取消",null)
                .setNeutralButton("自己写",(v,n)->customIntent()).create();
        for(int row=0;row<4;row++){
            LinearLayout line=row();choices.addView(line);
            for(int col=0;col<2;col++){
                final int index=row*2+col;
                TextView button=control(INTENT_NAMES[index],()->{
                    dialog.dismiss();intentText=INTENT_PROMPTS[index];
                    closeAnalysis();analyzePhoto();
                });
                button.setTextSize(14);
                button.setSelected(intentText.equals(INTENT_PROMPTS[index]));
                if(button.isSelected()){button.setTextColor(BG);button.setBackground(shape(LIME,16));}
                LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(0,d(48),1);
                size.setMargins(d(4),d(4),d(4),d(4));line.addView(button,size);
            }
        }
        dialog.show();
    }
    static final String[] INTENT_NAMES={"自动判断","突出主体","保留环境","人像","风景","街景建筑","美食","手办静物"};
    static final String[] INTENT_PROMPTS={"","突出当前主体，减少背景干扰",
            "保留环境氛围，同时让主体清楚","拍好人物，关注人物完整性与背景",
            "拍好风景，关注前景层次、地平线和天空","拍好街景或建筑，关注线条、透视和杂乱背景",
            "突出食物的质感，保留餐桌氛围","突出手办或静物的细节，避免背景抢眼"};
    String intentName(){
        for(int i=0;i<INTENT_NAMES.length;i++)if(intentText.equals(INTENT_PROMPTS[i]))return INTENT_NAMES[i];
        return "自定义";
    }
    void customIntent(){
        EditText text=new EditText(this);text.setHint("例如，突出手办，保留桌面氛围");
        text.setText(intentText);text.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(120)});
        new AlertDialog.Builder(this).setTitle("这次想怎么拍？").setView(text)
                .setPositiveButton("分析", (dialog,index)->{
                    intentText=text.getText().toString().trim();
                    closeAnalysis();analyzePhoto();
                }).setNegativeButton("取消",null).show();
    }
    void pickModels(){
        Intent files=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        try{startActivityForResult(files,41);}catch(ActivityNotFoundException e){toast("无法打开文件选择器");}
    }
    void analyzePhoto(){
        if(visionRow.getVisibility()==View.VISIBLE){closeAnalysis();return;}
        if(lens.session==null||!texture.isAvailable()||accepted!=null||loading||timing)return;
        if(vision==null)vision=new LocalVision(this);
        if(!vision.supported()){toast("本地深入分析需要兼容的 64 位 ARM 手机");return;}
        if(!vision.installed()){
            new AlertDialog.Builder(this).setTitle("导入本地模型")
                    .setMessage("请选择 Qwen3VL-2B-Instruct-Q4_K_M.gguf 和 mmproj-Qwen3VL-2B-Instruct-Q8_0.gguf，共约 1.55 GB。")
                    .setPositiveButton("选择文件",(dialog,index)->pickModels()).setNegativeButton("取消",null).show();
            return;
        }
        Bitmap raw=texture.getBitmap(384,512);
        if(raw==null){toast("画面暂不可用");return;}
        Matrix upright=new Matrix();upright.postRotate(lens.rotation);
        Bitmap frame=Bitmap.createBitmap(raw,0,0,raw.getWidth(),raw.getHeight(),upright,true);
        if(raw!=frame)raw.recycle();
        PointF selected=pinned?(aim.active?guidedAnchor():scene.tracked):null;
        String focus="";
        if(selected!=null){
            RectF rect=Composition.oriented(new RectF(selected.x,selected.y,selected.x,selected.y),lens.rotation,false);
            focus="我指定的主体在从左向右约"+Math.round(rect.left*100)+"%、从上往下约"+Math.round(rect.top*100)+"%处。";
        }
        final String selection=focus,goal=intentText;
        final int epoch=++visionEpoch;
        visionBusy=true;
        visionRow.setKeepScreenOn(true);
        snapshot.setImageBitmap(frame);visionRow.setVisibility(View.VISIBLE);
        panel.show(2);
        ((ScrollView)visionAnswer.getParent()).scrollTo(0,0);
        visionAnswer.setText("正在手机上分析这张画面…"+(goal.isEmpty()?"":"\n"+goal));
        visionTask=visionWorker.submit(()->{
            String answer;
            try{answer=(goal.isEmpty()?"本帧建议":goal)+" · 仅供参考\n"+vision.analyze(frame,goal,selection);}
            catch(InterruptedException e){return;}
            catch(Exception e){answer="分析未完成 · "+e.getMessage();}
            final String message=answer;
            ui.post(()->{
                if(epoch!=visionEpoch||!live||!resumed)return;
                visionBusy=false;visionTask=null;
                visionRow.setKeepScreenOn(false);
                visionAnswer.setText(message);panel.update();
            });
        });
    }
    void palette(){
        TextView reading=label("左冷右暖 · 上绿下洋红",13,MUTED);dock.addView(reading);
        Look base=looks.get(selected);int[] amount={100};
        ColorPad.Listener mix=(w,t)->{adjust[3]=base.recipe[3]+(w-base.recipe[3])*amount[0]/100;adjust[4]=base.recipe[4]+(t-base.recipe[4])*amount[0]/100;
            reading.setText("冷暖 "+adjust[3]+"    色调 "+adjust[4]);applyLook();};
        ColorPad pad=new ColorPad(this,adjust[3],adjust[4],mix);
        dock.addView(pad,new LinearLayout.LayoutParams(-1,d(75)));
        LinearLayout actions=row();dock.addView(actions);
        add(actions,control("复位",()->{Look look=looks.get(selected);adjust[3]=pad.warm=look.recipe[3];adjust[4]=pad.tint=look.recipe[4];strength=look.power;dock.removeAllViews();palette();applyLook();}));
        LinearLayout value=new LinearLayout(this);value.setOrientation(1);dock.addView(value,new LinearLayout.LayoutParams(-1,-2));
        dial(value,"调色强度",0,100,amount[0],v->v+"%",v->{amount[0]=v;mix.changed(pad.warm,pad.tint);});
    }
    void reframe(){
        LinearLayout buttons=row();dock.addView(buttons);
        add(buttons,control("完整画面",()->{photoCrop=null;applyLook();}));
        add(buttons,control("推荐构图",()->{photoCrop=initialCrop;applyLook();}));
        dock.addView(label("轻点原图可重新选择取景中心",13,MUTED));image.setImageBitmap(small);
    }
    void createDock(){
        dock=new LinearLayout(this);dock.setOrientation(1);dock.setBackgroundColor(BG);
        root.addView(dock,new LinearLayout.LayoutParams(-1,-2));dock.setVisibility(View.GONE);
    }
    void closeDock(){
        closeAnalysis();
        if(panel!=null){panel.detach();panel=null;}
        if(!live&&"重选构图".equals(openTool))image.setImageBitmap(shown);
        dock.setVisibility(View.GONE);dock.removeAllViews();filters=null;openTool="";
        if(dockButton!=null)highlight(dockButton,false);
        if(moreToolsButton!=null)CameraUi.skin(this,moreToolsButton,false);
        dockButton=null;
    }
    void tool(LinearLayout bar,String name,Runnable build){
        TextView button=control(name,()->{});add(bar,button);
        button.setOnClickListener(v->{
            boolean wasOpen=openTool.equals(name);closeDock();if(wasOpen)return;
            openTool=name;dockButton=button;build.run();
            if(dock.getChildCount()==0){closeDock();return;}
            highlight(button,true);dock.setVisibility(View.VISIBLE);
            if(!button.isShown()&&moreToolsButton!=null)CameraUi.skin(this,moreToolsButton,true);
        });
    }
    void highlight(TextView button,boolean active){
        CameraUi.skin(this,button,active);
    }
    LinearLayout band(LinearLayout parent){
        HorizontalScrollView scroller=new HorizontalScrollView(this);scroller.setHorizontalScrollBarEnabled(false);
        LinearLayout items=row();scroller.addView(items);parent.addView(scroller,new LinearLayout.LayoutParams(-1,-2));return items;
    }
    void filterMenu(){
        LinearLayout bar=row();dock.addView(bar);filters=row();addScrollingRow(bar,filters);
        add(bar,control("＋ 参考图",()->pick(REFERENCE)));fillFilters();
    }
    void fillFilters(){
        if(filters==null)return;
        filters.removeAllViews();for(int i=0;i<looks.size();i++){
            final int index=i;TextView chip=control(looks.get(i).name,()->chooseLook(index));add(filters,chip);
        }
        styleFilters();
        LinearLayout list=filters;list.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
            public boolean onPreDraw(){
                list.getViewTreeObserver().removeOnPreDrawListener(this);
                if(list==filters&&selected<list.getChildCount()){
                    View chip=list.getChildAt(selected);
                    HorizontalScrollView scroller=(HorizontalScrollView)list.getParent();
                    scroller.scrollTo(Math.max(0,chip.getLeft()-(scroller.getWidth()-chip.getWidth())/2),0);
                }
                return true;
            }
        });
    }
    void chooseLook(int index){chooseLook(index,looks.get(index).power);}
    void chooseLook(int index,int power){selected=index;Look l=looks.get(index);adjust=l.recipe.clone();strength=power;styleFilters();applyLook();if(live&&composing)updateRecommendations();}
    void styleFilters(){if(filters==null)return;for(int i=0;i<looks.size();i++){
        TextView t=(TextView)filters.getChildAt(i);highlight(t,i==selected);
    }}
    void pick(int request){
        if(loading||saving)return;Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        try{startActivityForResult(i,request);}catch(ActivityNotFoundException e){toast("设备缺少可用的照片选择器");}
    }
    void movie(){
        if(composing){composing=false;clearComposition();closeDock();}
        if(lens.session==null||loading||night||timing)return;
        new AlertDialog.Builder(this).setTitle("滤镜短片 · 最长 30 秒").setItems(new String[]{"开始无声录像","开始有声录像"},(d,i)->{
            if(i==1&&checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},31);return;}
            startMovie(i==1);
        }).show();
    }
    void startMovie(boolean mic){
        if(!live||isDestroyed()||clip!=null)return;
        try{clip=new Clip(this,mic);}catch(Exception e){toast("此设备无法启动短片编码器");return;}
        ending=false;clipStart=SystemClock.elapsedRealtime();
        clipPanel=new AlertDialog.Builder(this).setTitle("正在录制滤镜短片").setMessage("00:00").setCancelable(false)
            .setPositiveButton("结束并保存",(d,n)->endMovie(true)).setNegativeButton("放弃",(d,n)->endMovie(false)).show();
        clipPanel.getWindow().setGravity(Gravity.BOTTOM);clipFrame();
    }
    void clipFrame(){
        if(clip==null||ending)return;long elapsed=SystemClock.elapsedRealtime()-clipStart;
        if(elapsed>=30000){endMovie(true);return;}
        String clock=String.format(Locale.ROOT,"00:%02d",elapsed/1000);
        if(!clock.equals(clipPanel.getWindow().getDecorView().getTag())){clipPanel.setMessage(clock);clipPanel.getWindow().getDecorView().setTag(clock);}
        Bitmap frame=texture.getBitmap(Clip.WIDTH,Clip.HEIGHT);if(frame==null){endMovie(false);return;}
        Clip current=clip;Look look=looks.get(selected);int[] values=adjust.clone();int pow=strength;
        worker.execute(()->{Bitmap graded=null;try{
            graded=lab.print(frame,look,pow,values,0,false,0,0,"",0);current.frame(graded);
            ui.postDelayed(()->{if(clip==current&&!ending)clipFrame();},65);
        }catch(RuntimeException|LinkageError e){ui.post(()->{if(clip==current&&!ending){toast("视频滤镜或编码不可用");endMovie(false);}});}
        finally{frame.recycle();if(graded!=null)graded.recycle();}});
    }
    void endMovie(boolean keep){
        if(clip==null||ending)return;ending=true;Clip current=clip;clipPanel.dismiss();
        worker.execute(()->{File saved=null;try{if(keep)saved=current.finish();}catch(Exception e){ui.post(()->toast("短片过短或编码失败"));}
            finally{current.close();if(saved==null)current.file.delete();}
            File output=saved;ui.post(()->{clip=null;ending=false;if(output==null)return;
                if(isDestroyed()||!resumed){output.delete();return;}pendingMovie=output;
                try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("video/mp4").addCategory(Intent.CATEGORY_OPENABLE)
                    .putExtra(Intent.EXTRA_TITLE,"LUMA_"+System.currentTimeMillis()+".mp4"),32);}catch(ActivityNotFoundException e){output.delete();pendingMovie=null;toast("没有文件保存器");}
            });});
    }
    void video(){try{startActivityForResult(new Intent(MediaStore.ACTION_VIDEO_CAPTURE),VIDEO);}
        catch(ActivityNotFoundException e){toast("设备缺少可用的系统录像应用");}}
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(req==41&&result==RESULT_OK&&data!=null){
            if(vision==null)vision=new LocalVision(this);
            toast("正在导入并校验模型");
            visionWorker.execute(()->{
                try{
                    ClipData files=data.getClipData();
                    if(files==null)vision.importModel(data.getData());
                    else for(int i=0;i<files.getItemCount();i++)vision.importModel(files.getItemAt(i).getUri());
                    ui.post(()->toast(vision.installed()?"本地模型已就绪":"请再导入另一个模型文件"));
                }catch(Exception e){ui.post(()->toast("导入失败 · "+e.getMessage()));}
            });
            return;
        }
        if(req==32&&pendingMovie!=null){File file=pendingMovie;pendingMovie=null;
            if(result!=RESULT_OK||data==null||data.getData()==null){file.delete();return;}
            Uri dest=data.getData();worker.execute(()->{try(InputStream in=new FileInputStream(file);OutputStream out=getContentResolver().openOutputStream(dest,"wt")){
                byte[] buffer=new byte[65536];int n;while((n=in.read(buffer))!=-1)out.write(buffer,0,n);out.flush();ui.post(()->toast("短片已保存"));
            }catch(Exception e){ui.post(()->toast("短片写入失败"));}finally{file.delete();}});return;}
        if(result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();if(shelf.result(req,uri))return;
        if(req==PHOTO||req==REFERENCE)decode(uri,null,req==REFERENCE);
        if((req==DOCUMENT||req==33)&&original!=null)writePhoto(uri,false,req==33);
        if(req==VIDEO)toast("系统录像已完成");
    }
    public void shot(byte[] jpeg){
        if(!night&&quickCapture){
            loading=true;status("正在保留原片");
            worker.execute(()->{
                try{photoShelf.keep(jpeg,null);ui.post(()->{loading=false;status("原片已保留 · 可继续拍摄");toast("已存入最近照片");});}
                catch(IOException e){ui.post(()->{loading=false;toast("原片存储失败，已打开暗房，请手动保存");initialCrop=photoCrop=Composition.oriented(accepted,lens.shotRotation,front);decode(null,jpeg,false);});}
            });return;
        }
        if(!night){initialCrop=photoCrop=Composition.oriented(accepted,lens.shotRotation,front);decode(null,jpeg,false);return;}
        nightFrames.add(jpeg);
        if(nightFrames.size()<3){status("夜景 "+(nightFrames.size()+1)+"/3 · 请保持稳定");lens.capture();return;}
        night=false;ArrayList<byte[]> frames=new ArrayList<>(nightFrames);nightFrames.clear();loading=true;status("正在对齐并合成三帧");
        worker.execute(()->{try{Bitmap merged=NightStack.merge(frames);ui.post(()->{loading=false;if(isDestroyed())return;initialCrop=photoCrop=null;cameraJpeg=null;editingSource=null;restoreRecipe=null;undoEdits.clear();redoEdits.clear();lastEdit=null;original=merged;photoTime=System.currentTimeMillis();turns=aspect=0;mirror=false;recent=null;editorPage();});}
        catch(Exception|OutOfMemoryError e){ui.post(()->{loading=false;toast("夜景合成失败，请重试");});}});
    }
    void decode(Uri uri,byte[] data,boolean reference){
        if(loading)return;loading=true;status(reference?"正在分析参考图":"正在读取照片");
        worker.execute(()->{
            try{
                File stored=null;
                if(!reference){
                    try{stored=uri!=null&&"file".equals(uri.getScheme())?photoShelf.source(new File(uri.getPath()).getName()):photoShelf.keep(data,uri);}
                    catch(IOException e){if(data==null)throw e;ui.post(()->toast("本机原片未能保留，请在暗房手动保存"));}
                }
                final File kept=stored;
                byte[] retained=data!=null?data:kept!=null&&kept.getName().endsWith(".jpg")?java.nio.file.Files.readAllBytes(kept.toPath()):null;
                ImageDecoder.Source input=uri!=null?ImageDecoder.createSource(getContentResolver(),uri):ImageDecoder.createSource(ByteBuffer.wrap(data));
                int[] sourceSize=new int[2];
                Bitmap b=ImageDecoder.decodeBitmap(input,(decoder,info,src)->{
                    int w=info.getSize().getWidth(),h=info.getSize().getHeight();
                    int[] size=PhotoSize.decode(w,h,PhotoSize.LIMITS[photoQuality],Runtime.getRuntime().maxMemory());
                    sourceSize[0]=w;sourceSize[1]=h;
                    if(reference||retained!=null){double scale=Math.min(1,(reference?480.0:1440.0)/Math.max(w,h));size=new int[]{Math.max(1,(int)(w*scale)),Math.max(1,(int)(h*scale))};}
                    decoder.setTargetSize(size[0],size[1]);
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
                });
                if(reference){
                    Look look=Look.sample(b,"取色 "+(looks.size()-builtins+1));b.recycle();
                    ui.post(()->{if(isDestroyed())return;loading=false;looks.add(look);selected=looks.size()-1;saveLibrary();fillFilters();chooseLook(selected);toast("已保存并应用「"+look.name+"」");});
                }else{
                    long readTime=uri==null?System.currentTimeMillis():CaptureDate.read(getContentResolver(),uri);
                    final long taken=readTime==0&&kept!=null&&kept.getName().endsWith(".jpg")?kept.lastModified():readTime;
                    ui.post(()->{if(isDestroyed())return;loading=false;if(data==null){initialCrop=photoCrop=null;}cameraJpeg=retained;editingSource=kept;captureWidth=sourceSize[0];captureHeight=sourceSize[1];original=b;photoTime=taken;
                        turns=aspect=0;mirror=false;recent=null;
                        if(restoreRecipe!=null){try{EditState.apply(this,restoreRecipe);photoTime=restoreTime;}catch(RuntimeException e){toast("草稿无法恢复，已打开原片");}restoreRecipe=null;}
                        undoEdits.clear();redoEdits.clear();lastEdit=null;editorPage();});
                }
            }catch(Exception|OutOfMemoryError e){ui.post(()->{loading=false;restoreRecipe=null;toast("读取失败，请检查存储空间或尝试较小的图片");});}
        });
    }
    void saveLibrary(){
        try{JSONArray a=new JSONArray();for(int i=builtins;i<looks.size();i++)a.put(looks.get(i).json());
            getPreferences(0).edit().putString("looks",a.toString()).apply();
        }catch(JSONException e){toast("预设保存失败");}
    }
    void editorPage(){
        stopGuidance();live=false;level.refresh();ticket++;analysisEpoch++;ui.removeCallbacks(observe);if(lens!=null)lens.stop();base();
        header("映格  /  暗房","保存照片",this::save);
        image=new ImageView(this);image.setScaleType(ImageView.ScaleType.FIT_CENTER);image.setBackgroundColor(0xff090b09);
        root.addView(image,new LinearLayout.LayoutParams(-1,0,1));
        image.setOnTouchListener((v,e)->{
            if("重选构图".equals(openTool)){
                if(e.getAction()==MotionEvent.ACTION_DOWN)image.setImageBitmap(small);
                if(e.getAction()==MotionEvent.ACTION_UP){
                    float fit=Math.min((float)image.getWidth()/small.getWidth(),(float)image.getHeight()/small.getHeight());
                    float w=small.getWidth()*fit,h=small.getHeight()*fit;
                    float x=(e.getX()-(image.getWidth()-w)/2)/w,y=(e.getY()-(image.getHeight()-h)/2)/h;
                    if(x>=0&&x<=1&&y>=0&&y<=1)photoCrop=Composition.window(x,y,initialCrop.width());applyLook();
                }return true;
            }
            if(e.getAction()==MotionEvent.ACTION_DOWN){image.setImageBitmap(small);return true;}
            if(e.getAction()==MotionEvent.ACTION_UP||e.getAction()==MotionEvent.ACTION_CANCEL){image.setImageBitmap(shown);return true;}return true;});
        String dimensions=cameraJpeg==null?original.getWidth()+" × "+original.getHeight():"原片 "+captureWidth+" × "+captureHeight;
        sizeNote=label(dimensions+" · 按住查看原片",12,MUTED);root.addView(sizeNote);
        createDock();LinearLayout edit=row();if(initialCrop!=null)tool(edit,"重选构图",this::reframe);tool(edit,"调色盘",this::palette);tool(edit,"调参",this::tune);tool(edit,"高级调色",this::advanced);tool(edit,"影像实验室",this::labMenu);
        add(edit,control("AI 分析",this::analyzeSavedPhoto));
        undoButton=control("撤销",()->stepHistory(false));redoButton=control("重做",()->stepHistory(true));
        add(edit,control("预设库",()->{closeDock();shelf.open();}));add(edit,control("水印",this::watermark));
        add(edit,control("直方图",this::histogram));add(edit,control("画幅",()->choices("画幅 · 居中裁切",Print.RATIOS,aspect,n->{aspect=n;applyLook();})));
        add(edit,control("旋转",()->{turns=(turns+1)%4;applyLook();}));
        add(edit,control("镜像",()->{mirror=!mirror;applyLook();}));
        add(edit,control("重置",()->{closeDock();photoCrop=null;selected=turns=aspect=stamp=0;mirror=false;strength=100;Arrays.fill(adjust,0);styleFilters();applyLook();if(live&&composing)updateRecommendations();}));
        if(cameraJpeg!=null)add(edit,control("保存原片",()->save(true)));
        add(edit,control("分享成片",()->{if(recent==null)toast("请先保存当前成片");else share();}));
        toolbar(edit);LinearLayout bottom=row();bottom.setPadding(d(10),d(4),d(10),d(10));CameraUi.equal(this,bottom,control("返回相机",this::leave));CameraUi.equal(this,bottom,undoButton);CameraUi.equal(this,bottom,redoButton);root.addView(bottom);
        float scale=Math.min(1,1440f/Math.max(original.getWidth(),original.getHeight()));
        small=Bitmap.createScaledBitmap(original,Math.max(1,Math.round(original.getWidth()*scale)),Math.max(1,Math.round(original.getHeight()*scale)),true);applyLook();
    }
    void histogram(){
        if(shown==null){toast("请等待预览完成");return;}
        LinearLayout box=sheet();box.addView(new Histogram(this,shown),new LinearLayout.LayoutParams(-1,d(130)));
        box.addView(label("暗部                         中间调                         亮部",12,MUTED));
        new AlertDialog.Builder(this).setTitle("当前成片亮度").setView(box).setPositiveButton("完成",null).show();
    }
    void labMenu(){
        LinearLayout intensity=new LinearLayout(this);intensity.setOrientation(1);
        options(dock,ImageLab.NAMES,adjust[ImageLab.MODE],n->{
            if(n!=0&&adjust[ImageLab.MODE]==0&&adjust[ImageLab.AMOUNT]==0)adjust[ImageLab.AMOUNT]=80;
            adjust[ImageLab.MODE]=n;effectDial(intensity);applyLook();
        });
        dock.addView(intensity);effectDial(intensity);
    }
    void effectDial(LinearLayout box){
        box.removeAllViews();
        if(adjust[ImageLab.MODE]!=0)dial(box,"效果强度",0,100,adjust[ImageLab.AMOUNT],n->n+"%",n->{adjust[ImageLab.AMOUNT]=n;applyLook();});
    }
    void scheduleEffect(){
        ui.removeCallbacks(sampleEffect);
        if(live&&resumed&&adjust[ImageLab.MODE]>0&&adjust[ImageLab.AMOUNT]>0&&!isDestroyed())ui.postDelayed(sampleEffect,32);
    }
    final Runnable sampleEffect=new Runnable(){public void run(){
        if(!live||!resumed||isDestroyed())return;
        if(labBusy||lens.session==null||!texture.isAvailable()||clip!=null){scheduleEffect();return;}
        int previewWidth=Math.min(adjust[ImageLab.MODE]<=3?288:480,texture.getWidth());
        int previewHeight=Math.max(1,Math.round(previewWidth*(float)texture.getHeight()/Math.max(1,texture.getWidth())));
        Bitmap src=texture.getBitmap(previewWidth,previewHeight);if(src==null){scheduleEffect();return;}
        int mode=adjust[ImageLab.MODE],power=adjust[ImageLab.AMOUNT],generation=liveVersion;
        labBusy=true;
        previews.execute(()->{Bitmap out=null;
            try{out=lab.preview(src,mode,power);}catch(RuntimeException|LinkageError|OutOfMemoryError ignored){}
            if(out!=src)src.recycle();Bitmap result=out;
            ui.post(()->{labBusy=false;
                if(!live||!resumed||isDestroyed()||generation!=liveVersion){if(result!=null)result.recycle();scheduleEffect();return;}
                if(result==null){adjust[ImageLab.MODE]=0;labFrame.setImageDrawable(null);toast("此设备无法应用所选效果");return;}
                labFrame.setImageBitmap(result);scheduleEffect();
            });
        });
    }};
    void applyLook(){
        Look l=looks.get(selected);
        if(live){liveVersion++;if(adjust[ImageLab.MODE]==0||adjust[ImageLab.AMOUNT]==0)labFrame.setImageDrawable(null);scheduleEffect();Paint p=new Paint();p.setColorFilter(l.filter(strength,adjust));liveLayer.setLayerType(View.LAYER_TYPE_HARDWARE,p);liveLayer.setLayerPaint(p);}
        else if(small!=null){recordEdit();updateSize();recent=null;int version=++renderVersion;Bitmap src=small;int[] values=adjust.clone();
            final RectF renderCrop=photoCrop;int pow=strength,r=turns,a=aspect,s=stamp;boolean flip=mirror;long when=photoTime;String title=stampText();
            previews.execute(()->{if(version!=renderVersion)return;
                Bitmap out;try{out=lab.print(src,l,pow,values,r,flip,a,s,title,when,renderCrop);}
                catch(RuntimeException|LinkageError|OutOfMemoryError e){ui.post(()->{if(version==renderVersion&&!live){toast("预览失败，请关闭实验效果重试");}});return;}
                ui.post(()->{if(version!=renderVersion||live||isDestroyed()){out.recycle();return;}shown=out;image.setImageBitmap(out);});});}
    }
    interface Change {void set(int n);}
    LinearLayout sheet(){LinearLayout box=new LinearLayout(this);box.setOrientation(1);box.setPadding(d(18),d(8),d(18),d(8));return box;}
    interface Format {String value(int n);}
    interface Parameter {void show(LinearLayout box,int index);}
    void options(LinearLayout box,String[] names,int current,Change change){
        LinearLayout items=band(box);
        for(int i=0;i<names.length;i++){
            final int index=i;TextView chip=control(names[i],()->{
                for(int j=0;j<items.getChildCount();j++)highlight((TextView)items.getChildAt(j),j==index);
                change.set(index);
            });
            highlight(chip,i==current);add(items,chip);
        }
    }
    void parameters(String[] names,Parameter render){
        LinearLayout value=new LinearLayout(this);value.setOrientation(1);
        options(dock,names,0,n->{value.removeAllViews();render.show(value,n);});
        dock.addView(value);render.show(value,0);
    }
    void dial(LinearLayout box,String title,int min,int max,int value,Format format,Change change){
        LinearLayout line=row();box.addView(line);
        TextView reading=label(format.value(value),14,LIME);line.addView(reading,new LinearLayout.LayoutParams(d(80),-2));
        SeekBar scale=new SeekBar(this);scale.setMax(max-min);scale.setProgress(value-min);scale.setContentDescription(title);
        line.addView(scale,new LinearLayout.LayoutParams(0,d(48),1));
        scale.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int n,boolean user){if(user){reading.setText(format.value(min+n));change.set(min+n);}}
            public void onStartTrackingTouch(SeekBar bar){draggingEdit=true;}public void onStopTrackingTouch(SeekBar bar){draggingEdit=false;if(!live)recordEdit();}
        });
    }
    void tune(){
        String[] names={"强度","曝光","对比度","饱和度","冷暖","色调"};
        parameters(names,(box,n)->{
            if(n==0)dial(box,names[n],0,100,strength,v->v+"%",v->{strength=v;applyLook();});
            else dial(box,names[n],-100,100,adjust[n-1],v->n==1?String.format(Locale.ROOT,"%+.2f EV",v/50f):String.valueOf(v),v->{adjust[n-1]=v;applyLook();});
        });
    }
    void choices(String title,String[] items,int current,Change change){new AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(items,current,(dialog,n)->{change.set(n);dialog.dismiss();}).show();}
    void advanced(){
        ArrayList<String> names=new ArrayList<>(Arrays.asList(Finish.TONES));
        for(String color:new String[]{"红","黄","绿","青","蓝","洋红"})
            for(String channel:new String[]{"色相","饱和度","明度"})names.add(color+" · "+channel);
        parameters(names.toArray(new String[0]),(box,n)->{
            int index=n+5;
            dial(box,names.get(n),index>=8&&index<14?0:-100,100,adjust[index],String::valueOf,v->{adjust[index]=v;applyLook();});
        });
    }
    String stampText(){return stamp==4?signature+"\n"+(place+"  "+weather).trim():signature;}
    void watermark(){
        LinearLayout box=sheet();EditText field=new EditText(this);field.setSingleLine(true);field.setHint("署名（白边或角标）");field.setText(signature);
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(32)});box.addView(field);
        EditText location=new EditText(this),sky=new EditText(this);
        location.setHint("旅行手记 · 地点");sky.setHint("旅行手记 · 天气");location.setText(place);sky.setText(weather);
        for(EditText e:new EditText[]{location,sky}){e.setSingleLine();e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(40)});box.addView(e);}
        RadioGroup group=new RadioGroup(this);box.addView(group);for(int i=0;i<Print.STAMPS.length;i++){
            RadioButton r=new RadioButton(this);r.setText(Print.STAMPS[i]);r.setId(100+i);group.addView(r);}
        ScrollView scroll=new ScrollView(this);scroll.addView(box);group.check(100+stamp);new AlertDialog.Builder(this).setTitle("成片水印").setView(scroll).setNegativeButton("取消",null)
            .setPositiveButton("应用",(dialog,n)->{stamp=group.getCheckedRadioButtonId()-100;signature=field.getText().toString().trim();
                place=location.getText().toString().trim();weather=sky.getText().toString().trim();getPreferences(0).edit().putString("signature",signature).apply();applyLook();}).show();
    }
    String filename(){return "LUMA_"+new SimpleDateFormat("yyyyMMdd_HHmmss_SSS",Locale.ROOT).format(new Date())+".jpg";}
    void save(){save(false);}
    void save(boolean untouched){
        if(saving||loading||original==null)return;
        if(Build.VERSION.SDK_INT<29){
            try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("image/jpeg").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,(untouched?"ORIGINAL_":"")+filename()),untouched?33:DOCUMENT);}
            catch(ActivityNotFoundException e){toast("设备缺少文件保存器");}return;
        }
        writePhoto(null,true,untouched);
    }
    void writePhoto(Uri target,boolean gallery,boolean untouched){
        if(saving||original==null)return;saving=true;toast("正在导出 JPEG");
        final RectF exportCrop=photoCrop;final byte[] jpeg=cameraJpeg;
        final Bitmap src=original;final Look look=looks.get(selected);final int power=strength,r=turns,a=aspect,s=stamp;
        final int[] values=adjust.clone();final boolean flip=mirror;final String text=stampText();final long when=photoTime;final int revision=renderVersion;
        worker.execute(()->{
            Uri out=target;Bitmap result=null,full=null;
            try{
                if(!untouched){
                    if(jpeg!=null){
                        boolean heavy=values[ImageLab.MODE]!=0||values[10]+values[11]+values[12]+values[13]>0;
                        full=ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(jpeg)),(dec,info,source)->{
                            int w=info.getSize().getWidth(),h=info.getSize().getHeight();
                            long budget=(Runtime.getRuntime().maxMemory()-64L*1024*1024)/(heavy?20:12);
                            double scale=Math.min(1,Math.sqrt(Math.max(1000000L,budget)/((double)w*h)));
                            dec.setTargetSize(Math.max(1,(int)(w*scale)),Math.max(1,(int)(h*scale)));
                            dec.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);dec.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
                        });
                    }
                    result=lab.print(full==null?src:full,look,power,values,r,flip,a,s,text,when,exportCrop);
                }
                if(gallery){
                    ContentValues meta=new ContentValues();meta.put("_display_name",(untouched?"ORIGINAL_":"")+filename());meta.put("mime_type","image/jpeg");
                    meta.put("relative_path","Pictures/LumaLab");meta.put("is_pending",1);
                    out=getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,meta);
                }
                if(out==null)throw new IOException();
                try(OutputStream stream=getContentResolver().openOutputStream(out,"w")){
                    if(stream==null)throw new IOException();
                    if(untouched)stream.write(jpeg);else if(!result.compress(Bitmap.CompressFormat.JPEG,95,stream))throw new IOException();
                }
                if(gallery){ContentValues done=new ContentValues();done.put("is_pending",0);if(getContentResolver().update(out,done,null,null)<1)throw new IOException();}
                final Uri saved=out;final String actual=untouched?"":result.getWidth()+" × "+result.getHeight();
                ui.post(()->{saving=false;if(!untouched&&renderVersion==revision){recent=saved;sizeNote.setText("已保存 "+actual+" · 按住查看原片");}toast(untouched?"原片已保存":"照片已保存 · "+actual);});
            }catch(Exception|LinkageError|OutOfMemoryError e){
                if(gallery&&out!=null){try{getContentResolver().delete(out,null,null);}catch(Exception ignored){}}
                ui.post(()->{saving=false;toast("保存失败，请检查存储空间后重试");});
            }finally{if(result!=null)result.recycle();if(full!=null&&full!=result)full.recycle();}
        });
    }
    void share(){Intent i=new Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM,recent);
        i.setClipData(ClipData.newRawUri("照片",recent));i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivity(Intent.createChooser(i,"分享成片"));}
    void leave(){if(saving||loading){toast("请等待照片处理完成");return;}
        if(recent==null){new AlertDialog.Builder(this).setMessage(editingSource!=null?"返回相机并保留本次编辑草稿？":"放弃这次未保存的编辑并返回相机？")
            .setNegativeButton("继续编辑",null).setPositiveButton("返回相机",(q,k)->{persistDraft();finishEdit();}).show();}
        else finishEdit();
    }
    void finishEdit(){cameraJpeg=null;original=small=shown=null;recent=null;image=null;editingSource=null;lastEdit=null;cameraPage();}
    void recentPhotos(){
        if(loading||saving)return;
        File[] files=photoShelf.photos();
        if(files.length==0){toast("还没有保留的照片");return;}
        String[] names=new String[files.length];
        SimpleDateFormat date=new SimpleDateFormat("MM-dd HH:mm:ss",Locale.CHINA);
        for(int i=0;i<files.length;i++)names[i]=date.format(new Date(files[i].lastModified()))+" · "+(i+1);
        new AlertDialog.Builder(this).setTitle("本机原片 · 卸载会移除").setItems(names,(v,n)->{
            restoreRecipe=null;decode(Uri.fromFile(files[n]),null,false);
        }).setNegativeButton("关闭",null).show();
    }
    void resumeDraft(){
        if(loading||saving)return;
        try{JSONObject o=photoShelf.resume();File source=photoShelf.source(o.getString("file"));
            restoreRecipe=o.getString("recipe");restoreTime=o.optLong("time");decode(Uri.fromFile(source),null,false);
        }catch(Exception e){restoreRecipe=null;toast("没有可恢复的草稿");}
    }
    void persistDraft(){
        if(editingSource==null||original==null)return;
        File source=editingSource;String recipe=EditState.read(this);long time=photoTime;
        worker.execute(()->{try{photoShelf.saveDraft(source,recipe,time);}catch(Exception e){ui.post(()->toast("草稿保存失败，请手动保存照片"));}});
    }
    void recordEdit(){
        if(draggingEdit)return;
        String now=EditState.read(this);
        if(!historyRestore&&lastEdit!=null&&!now.equals(lastEdit)){
            undoEdits.addLast(lastEdit);while(undoEdits.size()>40)undoEdits.removeFirst();redoEdits.clear();
        }
        if(!now.equals(lastEdit)){lastEdit=now;persistDraft();}
        if(undoButton!=null){undoButton.setEnabled(!undoEdits.isEmpty());undoButton.setAlpha(undoEdits.isEmpty()?.4f:1);}
        if(redoButton!=null){redoButton.setEnabled(!redoEdits.isEmpty());redoButton.setAlpha(redoEdits.isEmpty()?.4f:1);}
    }
    void stepHistory(boolean redo){
        if(saving||loading)return;
        ArrayDeque<String> from=redo?redoEdits:undoEdits,to=redo?undoEdits:redoEdits;
        if(from.isEmpty())return;closeDock();to.addLast(EditState.read(this));
        historyRestore=true;
        try{EditState.apply(this,from.removeLast());editorPage();}finally{historyRestore=false;}
    }
    int[] exportBase(){
        int w=original.getWidth(),h=original.getHeight();
        if(cameraJpeg!=null){
            w=captureWidth;h=captureHeight;
            boolean heavy=adjust[ImageLab.MODE]!=0||adjust[10]+adjust[11]+adjust[12]+adjust[13]>0;
            long budget=(Runtime.getRuntime().maxMemory()-64L*1024*1024)/(heavy?20:12);
            double scale=Math.min(1,Math.sqrt(Math.max(1000000L,budget)/((double)w*h)));
            w=Math.max(1,(int)(w*scale));h=Math.max(1,(int)(h*scale));
        }
        return new int[]{w,h};
    }
    void updateSize(){
        if(sizeNote==null||original==null)return;int[] base=exportBase();
        int w=base[0],h=base[1];
        if(photoCrop!=null){w=Math.round(photoCrop.right*w)-Math.round(photoCrop.left*w);h=Math.round(photoCrop.bottom*h)-Math.round(photoCrop.top*h);}
        if(turns%2!=0){int t=w;w=h;h=t;}
        double ratio=aspect==0?(double)w/h:aspect==1?1:aspect==2?.8:16.0/9;
        int cw=Math.max(1,Math.min(w,(int)Math.round(h*ratio))),ch=Math.max(1,Math.min(h,(int)Math.round(w/ratio)));
        int longSide=Math.max(cw,ch);
        float unit=Math.max(1,Math.min(cw,ch)/100f);
        if(stamp==1){cw+=2*(int)(unit*2.2);ch+=(int)(unit*2.2)+(int)(unit*11);}
        sizeNote.setText("预计 "+cw+" × "+ch+(longSide<2560?" · 画面长边低于 2560":"")+" · 按住看原片");
    }
    void analyzeSavedPhoto(){
        if(loading||saving||small==null)return;
        new AlertDialog.Builder(this).setTitle("分析这张照片").setItems(INTENT_NAMES,(dialog,n)->{
            closeAnalysis();postPhoto=new PostPhoto(this,INTENT_PROMPTS[n]);postPhoto.start();
        }).setNegativeButton("取消",null).show();
    }
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    @Override public void onBackPressed(){if(!openTool.isEmpty()){closeDock();return;}if(live)super.onBackPressed();else leave();}
    @Override public boolean onKeyDown(int key,android.view.KeyEvent e){
        if(live&&(key==KeyEvent.KEYCODE_VOLUME_UP||key==KeyEvent.KEYCODE_VOLUME_DOWN)){if(e.getRepeatCount()==0)snap();return true;}
        return super.onKeyDown(key,e);
    }
}
