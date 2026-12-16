package studio.luma.camera;
import android.app.AlertDialog;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.concurrent.Future;

/** Suggestions refer to one immutable photograph. Applying a choice remains explicit. */
final class PostPhoto {
    final Studio s;final String goal;final Bitmap photo;final int revision;
    AlertDialog dialog;Future<?> textTask;volatile boolean closed;
    TextView words;ImageView preview;LinearLayout actions;
    PostPhoto(Studio s,String goal){
        this.s=s;this.goal=goal;revision=s.renderVersion;
        float scale=Math.min(1,512f/Math.max(s.original.getWidth(),s.original.getHeight()));
        photo=Bitmap.createScaledBitmap(s.original,Math.max(1,Math.round(s.original.getWidth()*scale)),Math.max(1,Math.round(s.original.getHeight()*scale)),true).copy(Bitmap.Config.ARGB_8888,false);
    }
    void start(){
        LinearLayout box=s.sheet();
        preview=new ImageView(s);preview.setScaleType(ImageView.ScaleType.FIT_CENTER);preview.setImageBitmap(photo);
        box.addView(preview,new LinearLayout.LayoutParams(-1,s.d(160)));
        words=s.label("正在检查这张原片的主体、边界和颜色…",14,Studio.INK);words.setGravity(Gravity.START);box.addView(words);
        actions=new LinearLayout(s);actions.setOrientation(1);box.addView(actions);
        ScrollView scroll=new ScrollView(s);scroll.addView(box);
        dialog=new AlertDialog.Builder(s).setTitle("拍后 AI · 点选才采用").setView(scroll).setNegativeButton("关闭",null).create();
        dialog.setOnDismissListener(v->close());dialog.show();
        int[] dims=s.exportBase();float floor=Math.min(1,2560f/Math.max(dims[0],dims[1]));
        s.worker.execute(()->{
            try{
                if(closed)return;
                Composition c=s.composer.analyze(photo,null,null,floor,"",0);
                Composition.Direction direction=c.direction(photo,null,0);
                RectF crop=new RectF(0,0,1,1);
                String reason="没有明确主体，保留完整画面";
                if(direction!=null){
                    FrameReview r=new FrameReview(c,direction,photo,floor);
                    crop=new RectF(r.preferFull?r.full:r.focused);
                    reason=r.preferFull?r.fullReason:r.focusReason;
                }
                ToneReview tone=new ToneReview(photo,crop);final RectF chosen=crop;final String explanation=reason+"\n"+tone.reason;
                s.ui.post(()->{
                    if(closed||s.isDestroyed())return;
                    words.setText(explanation+"\n裁框参考原片识别，文字建议仅供参考。");
                    TextView use=s.control("采用这个裁框",()->{
                        if(!valid())return;s.photoCrop=new RectF(chosen);s.initialCrop=new RectF(chosen);dialog.dismiss();s.editorPage();
                    });actions.addView(use);
                    TextView view=s.control("预览裁框 / 完整原片",()->{
                        if(preview.getTag()==null){
                            int x=Math.round(chosen.left*photo.getWidth()),y=Math.round(chosen.top*photo.getHeight());
                            int w=Math.round(chosen.right*photo.getWidth())-x,h=Math.round(chosen.bottom*photo.getHeight())-y;
                            preview.setImageBitmap(Bitmap.createBitmap(photo,x,y,w,h));preview.setTag(true);
                        }else{preview.setImageBitmap(photo);preview.setTag(null);}
                    });actions.addView(view);
                    for(int i=1;i<3;i++){final int n=i;
                        actions.addView(s.control("试色 · "+s.looks.get(tone.looks[n]).name+" "+tone.strengths[n]+"%",()->{
                            if(!valid())return;s.chooseLook(tone.looks[n],tone.strengths[n]);dialog.dismiss();
                        }));
                    }
                    actions.addView(s.control("深入解读这张照片",()->deeper(explanation)));
                });
            }catch(Exception e){s.ui.post(()->{if(!closed)words.setText("这张照片暂时无法分析，请保留原片重试");});}
        });
    }
    boolean valid(){
        if(s.live||s.renderVersion!=revision){s.toast("照片编辑已变化，请重新分析");dialog.dismiss();return false;}return true;
    }
    void deeper(String explanation){
        if(textTask!=null&&!textTask.isDone())return;
        if(s.vision==null)s.vision=new LocalVision(s);
        if(!s.vision.supported()||!s.vision.installed()){words.setText(explanation+"\n深入解读需要先在相机中安装本地模型");return;}
        words.setText(explanation+"\n正在离线解读这张照片，可随时关闭。");
        textTask=s.visionWorker.submit(()->{
            String answer;
            try{answer=s.vision.analyze(photo,goal,"这是已经拍下的照片。优先建议裁切与颜色。需要改变站位或光线的建议要说明是下次拍摄。");}
            catch(InterruptedException e){return;}
            catch(Exception e){answer="深入解读未完成，可稍后重试";}
            final String result=answer;s.ui.post(()->{if(!closed&&!s.isDestroyed())words.setText(explanation+"\n\n"+result);});
        });
    }
    void close(){closed=true;if(textTask!=null)textTask.cancel(true);if(dialog!=null&&dialog.isShowing())dialog.dismiss();}
}
