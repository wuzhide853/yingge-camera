package studio.luma.camera;

import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.drawable.*;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import java.util.*;

/** Compact primary controls, with a labelled, scrollable secondary tool sheet. */
final class CameraUi {
    static void skin(Studio s,TextView button,boolean active){
        GradientDrawable shape=s.shape(active?Studio.LIME:Studio.PANEL,14);
        shape.setStroke(s.d(1),active?0xffe7f6bd:0xff343d33);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(active?0x24506a2e:0x30d9ed9d),shape,null));
        button.setTextColor(active?Studio.BG:Studio.INK);button.setSelected(active);
    }
    static void accessibleButton(TextView view){
        view.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View host,AccessibilityNodeInfo info){
                super.onInitializeAccessibilityNodeInfo(host,info);info.setClassName("android.widget.Button");
            }
        });
    }
    static void equal(Studio s,LinearLayout row,View view){
        if(view.getParent()!=null)((android.view.ViewGroup)view.getParent()).removeView(view);
        if(view instanceof TextView){TextView t=(TextView)view;t.setTextSize(13);t.setSingleLine(false);t.setMaxLines(2);t.setPadding(s.d(5),s.d(3),s.d(5),s.d(3));}
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,s.d(50),1);
        p.setMargins(s.d(3),s.d(2),s.d(3),s.d(2));row.addView(view,p);
    }
    static void toolbar(Studio s,LinearLayout tools){
        LinearLayout bar=s.row();bar.setPadding(s.d(8),s.d(5),s.d(8),s.d(3));
        LinearLayout filter=s.row();s.tool(filter,"滤镜",s::filterMenu);equal(s,bar,filter.getChildAt(0));
        ArrayList<TextView> extra=new ArrayList<>();TextView ai=null,palette=null;
        for(int i=0;i<tools.getChildCount();i++){
            TextView item=(TextView)tools.getChildAt(i);String name=item.getText().toString();
            if(name.equals(s.live?"AI 构图":"AI 分析"))ai=item;
            else if(name.equals("调色盘"))palette=item;
            else extra.add(item);
        }
        if(ai!=null)equal(s,bar,ai);
        if(palette!=null)equal(s,bar,palette);
        s.moreToolsButton=s.control("更多",()->showTools(s,extra));
        s.moreToolsButton.setContentDescription(s.live?"更多拍摄工具":"更多编辑工具");equal(s,bar,s.moreToolsButton);
        s.root.addView(bar);
    }
    static int group(String name,boolean live){
        if(live){
            if(name.equals("继续编辑")||name.equals("照片像素"))return 2;
            if(name.startsWith("快速拍摄")||name.startsWith("定时")||name.endsWith(" 秒")||name.equals("补光")||name.startsWith("补光")||name.equals("专业拍摄")||name.equals("高像素"))return 0;
            return 1;
        }
        if(name.equals("重选构图")||name.equals("画幅")||name.equals("旋转")||name.equals("镜像"))return 0;
        if(name.equals("调参")||name.equals("高级调色")||name.equals("影像实验室")||name.equals("直方图")||name.equals("预设库"))return 1;
        return 2;
    }
    static void showTools(Studio s,List<TextView> tools){
        LinearLayout box=s.sheet();box.setPadding(s.d(12),s.d(6),s.d(12),s.d(12));
        ScrollView scroll=new ScrollView(s);scroll.setFillViewport(false);scroll.addView(box);
        AlertDialog dialog=new AlertDialog.Builder(s).setTitle(s.live?"拍摄工具":"编辑工具").setView(scroll).setNegativeButton("收起",null).create();
        String[] sections=s.live?new String[]{"拍摄设置","辅助与创作","照片与草稿"}:new String[]{"构图与画幅","调色与质感","保存与管理"};
        for(int n=0;n<sections.length;n++){
            TextView title=s.label(sections[n],12,Studio.MUTED);title.setGravity(Gravity.START);title.setPadding(s.d(5),s.d(12),0,s.d(6));box.addView(title);
            LinearLayout row=null;int count=0;
            for(TextView source:tools){
                if(group(source.getText().toString(),s.live)!=n)continue;
                if(count%2==0){row=s.row();box.addView(row);}
                TextView proxy=s.control(source.getText().toString(),()->{dialog.dismiss();source.performClick();});
                proxy.setEnabled(source.isEnabled());skin(s,proxy,source.isSelected());equal(s,row,proxy);count++;
            }
            if(count==0)box.removeView(title);
            else if(count%2==1){View space=new View(s);equal(s,row,space);}
        }
        dialog.show();
        if(dialog.getWindow()!=null){
            dialog.getWindow().setBackgroundDrawable(s.shape(0xff191f1a,22));
            int height=s.getResources().getDisplayMetrics().heightPixels;
            android.view.ViewGroup.LayoutParams params=scroll.getLayoutParams();params.height=Math.min(s.d(400),(int)(height*.50f));scroll.setLayoutParams(params);
        }
    }
    static void shutter(Studio s,TextView button){
        GradientDrawable ring=new GradientDrawable();ring.setShape(GradientDrawable.OVAL);ring.setColor(Studio.BG);ring.setStroke(s.d(2),Studio.LIME);
        GradientDrawable fill=new GradientDrawable();fill.setShape(GradientDrawable.OVAL);fill.setColor(Studio.LIME);
        LayerDrawable layers=new LayerDrawable(new android.graphics.drawable.Drawable[]{ring,fill});layers.setLayerInset(1,s.d(7),s.d(7),s.d(7),s.d(7));
        GradientDrawable mask=new GradientDrawable();mask.setShape(GradientDrawable.OVAL);mask.setColor(-1);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x4053712d),layers,mask));
        button.setTextSize(13);button.setTextColor(Studio.BG);button.setPadding(0,0,0,0);button.setContentDescription("拍摄照片");
    }
}
