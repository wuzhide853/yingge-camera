package studio.luma.camera;

import android.graphics.*;
import android.content.res.ColorStateList;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

/** Fixed-height camera controls. Pages never cover the viewfinder. */
final class CompositionPanel {
    final Studio s;
    final LinearLayout top,body;
    final FrameLayout pages;
    final TextView zoom,subject,detail,cancel,intent;
    final TextView[] tabs=new TextView[3];
    final View[] content=new View[3];
    int page;
    CompositionPanel(Studio s){
        this.s=s;
        s.cameraHeader.setVisibility(View.GONE);
        s.cameraTools.setVisibility(View.GONE);
        s.zoomLabel.setVisibility(View.GONE);
        top=s.row();top.setPadding(s.d(16),0,s.d(8),0);
        TextView title=text("AI 构图",19,Studio.INK);
        title.setGravity(Gravity.CENTER_VERTICAL);top.addView(title,new LinearLayout.LayoutParams(0,-1,1));
        zoom=button(s.zoomLabel.getText().toString(),()->s.zoomLabel.performClick());
        top.addView(zoom,new LinearLayout.LayoutParams(s.d(56),s.d(48)));
        TextView exit=button("退出",()->{s.composing=false;s.clearComposition();s.closeDock();s.status("轻点画面对焦");});
        top.addView(exit,new LinearLayout.LayoutParams(s.d(56),s.d(48)));
        s.root.addView(top,0,new LinearLayout.LayoutParams(-1,s.d(52)));
        ((ViewGroup)s.hint.getParent()).removeView(s.hint);
        s.hint.setBackgroundColor(Studio.BG);s.hint.setTextSize(12);
        s.hint.setMaxLines(2);s.hint.setGravity(Gravity.CENTER);
        s.root.addView(s.hint,1,new LinearLayout.LayoutParams(-1,s.d(40)));
        body=new LinearLayout(s);body.setOrientation(1);body.setPadding(s.d(12),s.d(8),s.d(12),s.d(8));
        body.setBackground(s.shape(0xff191f1a,24));s.dock.addView(body);
        LinearLayout nav=s.row();String[] names={"取景","试色","深入分析"};
        for(int i=0;i<3;i++){final int n=i;tabs[i]=button(names[i],()->show(n));nav.addView(tabs[i],new LinearLayout.LayoutParams(0,s.d(44),1));}
        body.addView(nav);
        pages=new FrameLayout(s);body.addView(pages,new LinearLayout.LayoutParams(-1,s.d(120)));
        LinearLayout compose=column();content[0]=compose;
        subject=text("正在观察画面",15,Studio.INK);subject.setSingleLine(true);subject.setEllipsize(android.text.TextUtils.TruncateAt.END);
        detail=text("长按画面，指定您想拍的主体",12,Studio.MUTED);detail.setMaxLines(2);
        compose.addView(subject,new LinearLayout.LayoutParams(-1,s.d(30)));
        compose.addView(detail,new LinearLayout.LayoutParams(-1,s.d(34)));
        LinearLayout options=s.row();addEqual(options,s.fullButton);addEqual(options,s.focusButton);compose.addView(options);
        LinearLayout colors=column();content[1]=colors;
        TextView caption=text("选一款试色 · 点选后应用",12,Studio.MUTED);
        colors.addView(caption,new LinearLayout.LayoutParams(-1,s.d(26)));
        colors.addView(s.colorCards,new LinearLayout.LayoutParams(-1,s.d(54)));
        s.colorReason.setMaxLines(2);colors.addView(s.colorReason,new LinearLayout.LayoutParams(-1,s.d(38)));
        LinearLayout ai=column();content[2]=ai;
        LinearLayout aiBar=s.row();
        intent=button("拍摄意图  ›",s::editIntent);addEqual(aiBar,intent);
        cancel=button("停止分析",s::closeAnalysis);addEqual(aiBar,cancel);
        ai.addView(aiBar);
        ai.addView(s.visionRow,new LinearLayout.LayoutParams(-1,s.d(68)));
        for(View v:content)pages.addView(v,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout actions=s.row();addEqual(actions,s.guideButton);addEqual(actions,s.acceptButton);body.addView(actions);
        show(0);
    }
    LinearLayout column(){LinearLayout v=new LinearLayout(s);v.setOrientation(1);return v;}
    TextView text(String value,int size,int color){TextView v=s.label(value,size,color);v.setTypeface(Typeface.create("sans-serif",0));return v;}
    TextView button(String name,Runnable action){TextView v=s.control(name,action);v.setTextSize(13);v.setPadding(s.d(6),0,s.d(6),0);return v;}
    void addEqual(LinearLayout parent,TextView v){
        v.setTextSize(13);v.setPadding(s.d(6),0,s.d(6),0);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,s.d(48),1);p.setMargins(s.d(3),s.d(2),s.d(3),s.d(2));parent.addView(v,p);
    }
    void style(TextView v,boolean selected,boolean primary){
        v.setSelected(selected);v.setAlpha(v.isEnabled()?1:.38f);
        int bg=primary?Studio.LIME:selected?0xff35432c:0xff232b24;
        GradientDrawable g=s.shape(bg,14);g.setStroke(s.d(1),selected?0xffa8bf79:0xff313c32);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x305d7d55),g,null));
        v.setTextColor(primary?Studio.BG:selected?Studio.LIME:Studio.INK);
    }
    void filter(TextView chip,boolean selected){style(chip,selected,false);}
    void show(int n){
        page=n;
        for(int i=0;i<3;i++){content[i].setVisibility(i==n?View.VISIBLE:View.GONE);style(tabs[i],i==n,false);}
        if(n==2&&s.visionRow.getVisibility()!=View.VISIBLE){
            s.visionRow.setVisibility(View.VISIBLE);s.visionAnswer.setText("分析一张当前画面，给出主体与背景建议。\n手机离线运行，通常需要数十秒。");
        }
        update();
    }
    void summary(){
        if(s.accepted!=null){subject.setText("构图已采用");detail.setText("按快门拍摄，或重新选择构图");}
        else{
            subject.setText(s.pinned?"已指定主体":s.proposal!=null&&s.proposal.detected?"发现 · "+s.proposal.subjectName:"正在观察画面");
            detail.setText(s.aim.active?s.currentAdvice:s.proposal==null?"长按画面，指定您想拍的主体":"长按可换主体 · 开启引导调整取景");
        }
        s.colorReason.setText(s.tones==null?"正在比较画面中的颜色":s.tones.reason);
    }
    void update(){
        summary();style(s.fullButton,s.wholeFrame,false);style(s.focusButton,!s.wholeFrame,false);
        style(s.guideButton,false,false);style(s.acceptButton,false,true);
        cancel.setText(s.visionBusy?"停止分析":s.visionAnswer.getText().toString().startsWith("分析一张")?"分析当前画面":"重新分析");
        cancel.setOnClickListener(v->{boolean busy=s.visionBusy;s.closeAnalysis();if(!busy)s.analyzePhoto();});
        cancel.setEnabled(s.accepted==null&&!s.requestingGuide);style(cancel,false,false);
        intent.setText(s.intentName()+"  ›");intent.setContentDescription("拍摄意图，当前"+s.intentName());style(intent,false,false);
    }
    void detach(){
        s.root.removeView(top);s.root.removeView(s.hint);
        FrameLayout.LayoutParams badge=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);badge.topMargin=s.d(12);
        s.hint.setBackground(s.shape(0xc5252c25,12));s.stage.addView(s.hint,badge);
        s.cameraHeader.setVisibility(View.VISIBLE);s.cameraTools.setVisibility(View.VISIBLE);
        s.zoomLabel.setVisibility(View.VISIBLE);
    }
    static void frame(Canvas c,Paint p,RectF r,float dp,boolean crop){
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp);p.setColor(crop?0x70d9ed9d:0x5091d9ff);
        c.drawRoundRect(r,dp*6,dp*6,p);
        p.setStrokeWidth(dp*2);p.setColor(crop?Studio.LIME:0xff91d9ff);
        float len=Math.min(dp*18,Math.min(r.width(),r.height())/5);
        for(int x=0;x<2;x++)for(int y=0;y<2;y++){
            float a=x==0?r.left:r.right,b=y==0?r.top:r.bottom;
            c.drawLine(a,b,a+(x==0?len:-len),b,p);c.drawLine(a,b,a,b+(y==0?len:-len),p);
        }
        p.setStyle(Paint.Style.FILL);
    }
    static void scan(Canvas c,Paint p,int w,int h,float dp){
        if(!android.animation.ValueAnimator.areAnimatorsEnabled())return;
        float progress=(android.os.SystemClock.uptimeMillis()%1800)/1800f;
        float y=h*(.12f+.76f*progress);
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0,y-36*dp,0,y,new int[]{0x00d9ed9d,0x20d9ed9d},null,Shader.TileMode.CLAMP));
        c.drawRect(w*.06f,y-36*dp,w*.94f,y,p);p.setShader(null);
        p.setColor(0x99d9ed9d);p.setStrokeWidth(dp);c.drawLine(w*.06f,y,w*.94f,y,p);
    }
}
