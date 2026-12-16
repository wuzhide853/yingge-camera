package studio.luma.camera;
import android.graphics.RectF;
import org.json.*;

/** Small editing recipe, without image buffers. */
final class EditState {
    static String read(Studio s){
        try{
            JSONObject o=new JSONObject();
            o.put("look",s.selected);o.put("strength",s.strength);o.put("turns",s.turns);
            o.put("aspect",s.aspect);o.put("stamp",s.stamp);o.put("mirror",s.mirror);
            o.put("signature",s.signature);o.put("place",s.place);o.put("weather",s.weather);
            JSONArray a=new JSONArray();for(int n:s.adjust)a.put(n);o.put("adjust",a);
            if(s.photoCrop!=null)o.put("crop",new JSONArray(new double[]{s.photoCrop.left,s.photoCrop.top,s.photoCrop.right,s.photoCrop.bottom}));
            if(s.initialCrop!=null)o.put("initialCrop",new JSONArray(new double[]{s.initialCrop.left,s.initialCrop.top,s.initialCrop.right,s.initialCrop.bottom}));
            return o.toString();
        }catch(JSONException e){throw new IllegalStateException(e);}
    }
    static void apply(Studio s,String json){
        try{
            JSONObject o=new JSONObject(json);
            s.selected=Math.max(0,Math.min(s.looks.size()-1,o.getInt("look")));
            s.strength=o.getInt("strength");s.turns=o.getInt("turns");s.aspect=o.getInt("aspect");
            s.stamp=o.getInt("stamp");s.mirror=o.getBoolean("mirror");
            s.signature=o.optString("signature");s.place=o.optString("place");s.weather=o.optString("weather");
            JSONArray a=o.getJSONArray("adjust");for(int i=0;i<s.adjust.length;i++)s.adjust[i]=a.optInt(i);
            JSONArray r=o.optJSONArray("crop");
            s.photoCrop=r==null?null:new RectF((float)r.getDouble(0),(float)r.getDouble(1),(float)r.getDouble(2),(float)r.getDouble(3));
            JSONArray initial=o.optJSONArray("initialCrop");
            s.initialCrop=initial==null?null:new RectF((float)initial.getDouble(0),(float)initial.getDouble(1),(float)initial.getDouble(2),(float)initial.getDouble(3));
        }catch(JSONException e){throw new IllegalArgumentException("草稿格式不完整",e);}
    }
}
