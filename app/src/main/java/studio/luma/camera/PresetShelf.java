package studio.luma.camera;
import android.app.*;
import android.content.*;
import android.net.Uri;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

final class PresetShelf {
    private static final int IMPORT=21,EXPORT=22;
    private final Studio s;
    PresetShelf(Studio s){this.s=s;}
    void open(){
        String[] menu={"另存当前调色","管理我的预设","免费预设包","导入预设包","导出我的预设包"};
        new AlertDialog.Builder(s).setTitle("预设库").setItems(menu,(dialog,i)->{
            if(i==0)name(null);else if(i==1)manage();else if(i==2)catalog();else document(i==3);
        }).show();
    }
    private void name(Look existing){
        EditText field=new EditText(s);field.setSingleLine(true);field.setHint("预设名称");
        if(existing!=null)field.setText(existing.name);
        new AlertDialog.Builder(s).setTitle(existing==null?"另存当前调色":"重命名").setView(field).setNegativeButton("取消",null)
            .setPositiveButton("保存",(d,n)->{
                String title=field.getText().toString().trim();if(title.isEmpty()||title.length()>64){s.toast("名称需要 1 至 64 个字符");return;}
                if(existing!=null){existing.name=title;s.saveLibrary();s.fillFilters();return;}
                try{Look copy=Look.read(s.looks.get(s.selected).json());copy.name=title;copy.recipe=s.adjust.clone();copy.power=s.strength;install(Collections.singletonList(copy));}
                catch(JSONException e){s.toast("保存失败");}
            }).show();
    }
    private void install(List<Look> newLooks){
        if(newLooks.isEmpty()||newLooks.size()+s.looks.size()-s.builtins>200){s.toast("最多可保存 200 个预设");return;}
        int first=s.looks.size();s.looks.addAll(newLooks);s.selected=first;s.saveLibrary();s.fillFilters();s.chooseLook(first);s.toast("已保存 "+newLooks.size()+" 个预设");
    }
    private void manage(){
        int count=s.looks.size()-s.builtins;if(count==0){s.toast("还没有自定义预设");return;}
        String[] names=new String[count];for(int i=0;i<count;i++)names[i]=s.looks.get(s.builtins+i).name;
        new AlertDialog.Builder(s).setTitle("我的预设").setItems(names,(d,n)->{
            int index=s.builtins+n;Look look=s.looks.get(index);
            new AlertDialog.Builder(s).setTitle(look.name).setItems(new String[]{"应用","重命名","删除"},(dd,k)->{
                if(k==0){s.chooseLook(index);return;}if(k==1){name(look);return;}
                new AlertDialog.Builder(s).setMessage("删除「"+look.name+"」？").setNegativeButton("取消",null).setPositiveButton("删除",(dlg,btn)->{
                    boolean current=s.selected==index;s.looks.remove(index);
                    if(current)s.selected=0;else if(s.selected>index)s.selected--;
                    s.saveLibrary();s.fillFilters();if(current)s.chooseLook(0);
                }).show();
            }).show();
        }).show();
    }
    private void catalog(){
        String[] titles={"街头银盐 · 2 款","旅行风景 · 2 款","餐桌暖光 · 2 款"};
        new AlertDialog.Builder(s).setTitle("免费预设包 · 本机可用").setItems(titles,(d,n)->{
            int[][] bases={{4,22},{6,11},{1,21}};String[][] names={{"街头粗粒","雾面黑白"},{"海岛晴空","山脊冷光"},{"日光餐桌","暖橙特写"}};
            List<Look> pack=new ArrayList<>();
            try{for(int i=0;i<2;i++){
                Look l=Look.read(s.looks.get(bases[n][i]).json());l.name=names[n][i];
                l.recipe[8]=n==0?35:5;l.recipe[9]=12+i*10;l.recipe[5]=-6;l.recipe[7]=6;
                pack.add(l);
            }install(pack);}catch(JSONException e){s.toast("预设包读取失败");}
        }).show();
    }
    private void document(boolean read){
        if(!read&&s.looks.size()==s.builtins){s.toast("先保存一个预设");return;}
        Intent intent=new Intent(read?Intent.ACTION_OPEN_DOCUMENT:Intent.ACTION_CREATE_DOCUMENT).setType(read?"*/*":"application/json").addCategory(Intent.CATEGORY_OPENABLE);
        if(!read)intent.putExtra(Intent.EXTRA_TITLE,"映格预设.json");
        try{s.startActivityForResult(intent,read?IMPORT:EXPORT);}catch(ActivityNotFoundException e){s.toast("缺少系统文件选择器");}
    }
    boolean result(int request,Uri uri){
        if(request!=IMPORT&&request!=EXPORT)return false;
        try{
            if(request==EXPORT){
                JSONArray list=new JSONArray();for(int i=s.builtins;i<s.looks.size();i++)list.put(s.looks.get(i).json());
                byte[] bytes=new JSONObject().put("format","luma.looks").put("version",1).put("looks",list).toString().getBytes(StandardCharsets.UTF_8);
                try(OutputStream out=s.getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException();out.write(bytes);}
                s.toast("预设包已导出");
            }else{
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                try(InputStream in=s.getContentResolver().openInputStream(uri)){
                    byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(bytes.size()+n>512000)throw new IOException();bytes.write(buf,0,n);}
                }
                JSONObject obj=new JSONObject(bytes.toString("UTF-8"));
                if(!"luma.looks".equals(obj.getString("format"))||obj.getInt("version")!=1)throw new IOException();
                JSONArray list=obj.getJSONArray("looks");if(list.length()>200||list.length()==0)throw new IOException();
                List<Look> parsed=new ArrayList<>();for(int i=0;i<list.length();i++)parsed.add(Look.read(list.getJSONObject(i)));
                install(parsed);
            }
        }catch(Exception e){s.toast("文件格式不受支持或读写失败");}
        return true;
    }
}
