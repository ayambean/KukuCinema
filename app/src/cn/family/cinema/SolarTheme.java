package cn.family.cinema;

import org.json.*;
import java.text.SimpleDateFormat;
import java.util.*;

/** Local approximate sunrise/sunset, NOAA fractional-year equations (90.833 degree zenith).
 * https://gml.noaa.gov/grad/solcalc/solareqns.PDF. No network or location permission. */
final class SolarTheme {
    static JSONObject validate(JSONObject in)throws Exception{
        String mode=in.optString("mode","auto");if(!Arrays.asList("auto","light","dark").contains(mode))throw new IllegalArgumentException("请选择自动、日间或夜间主题");
        JSONObject out=new JSONObject().put("mode",mode);
        if(in.has("latitude")||in.has("longitude")){
            double lat=in.getDouble("latitude"),lon=in.getDouble("longitude");String zone=in.optString("timezone","Asia/Shanghai"),city=in.optString("city").trim();
            if(!Double.isFinite(lat)||!Double.isFinite(lon)||Math.abs(lat)>90||Math.abs(lon)>180)throw new IllegalArgumentException("经纬度超出范围");
            if(!Arrays.asList(TimeZone.getAvailableIDs()).contains(zone))throw new IllegalArgumentException("时区无效");
            if(city.isEmpty()||city.length()>60)throw new IllegalArgumentException("请填写城市名称");
            out.put("city",city).put("latitude",lat).put("longitude",lon).put("timezone",zone);
        }
        return out;
    }
    static JSONObject snapshot(JSONObject config,long now,boolean clockReady)throws Exception{
        JSONObject out=new JSONObject(config.toString());String mode=config.optString("mode","auto");
        boolean located=config.has("latitude")&&config.has("longitude");boolean dark="dark".equals(mode);
        out.put("mode",mode).put("locationSet",located).put("clockReady",clockReady);
        String note=located?"":"设置城市后按日出日落自动切换";
        if(located&&clockReady){
            TimeZone zone=TimeZone.getTimeZone(config.optString("timezone","Asia/Shanghai"));Calendar cal=Calendar.getInstance(zone);cal.setTimeInMillis(now);
            long[] times=times(cal,config.getDouble("latitude"),config.getDouble("longitude"));
            if(times[0]<0){boolean polarDay=times[0]==-1;dark=polarDay?false:true;note=polarDay?"当地处于极昼":"当地处于极夜";}
            else{
                dark=now<times[0]||now>=times[1];SimpleDateFormat fmt=new SimpleDateFormat("HH:mm",Locale.US);fmt.setTimeZone(zone);
                out.put("sunrise",fmt.format(new Date(times[0]))).put("sunset",fmt.format(new Date(times[1]))).put("sunriseAt",times[0]).put("sunsetAt",times[1]);
                note=config.optString("city")+" · 日出 "+out.getString("sunrise")+" · 日落 "+out.getString("sunset");
            }
        }else if(!clockReady){dark=true;note="电视待校时，自动模式暂用夜间配色";}
        if("light".equals(mode))dark=false;else if("dark".equals(mode))dark=true;
        String status;
        if("light".equals(mode))status="始终日间 · 不自动切换";
        else if("dark".equals(mode))status="始终夜间 · 不自动切换";
        else if(!located)status="自动切换待设置城市";
        else if(!clockReady)status="等待电视校时 · 暂用夜间配色";
        else status="自动切换 · 当前"+(dark?"夜间":"日间");
        return out.put("dark",dark).put("status",status).put("note",status+"\n"+note);
    }
    static long[] times(Calendar local,double latitude,double longitude){
        double gamma=2*Math.PI/local.getActualMaximum(Calendar.DAY_OF_YEAR)*(local.get(Calendar.DAY_OF_YEAR)-1);
        double eq=229.18*(.000075+.001868*Math.cos(gamma)-.032077*Math.sin(gamma)-.014615*Math.cos(2*gamma)-.040849*Math.sin(2*gamma));
        double decl=.006918-.399912*Math.cos(gamma)+.070257*Math.sin(gamma)-.006758*Math.cos(2*gamma)+.000907*Math.sin(2*gamma)-.002697*Math.cos(3*gamma)+.00148*Math.sin(3*gamma);
        double lat=Math.toRadians(latitude),cos=Math.cos(Math.toRadians(90.833))/(Math.cos(lat)*Math.cos(decl))-Math.tan(lat)*Math.tan(decl);
        if(cos>1)return new long[]{-2,-2};if(cos< -1)return new long[]{-1,-1};
        double hour=Math.toDegrees(Math.acos(cos));Calendar utc=Calendar.getInstance(TimeZone.getTimeZone("UTC"));utc.clear();utc.set(local.get(Calendar.YEAR),local.get(Calendar.MONTH),local.get(Calendar.DAY_OF_MONTH));long midnight=utc.getTimeInMillis();
        return new long[]{midnight+Math.round((720-4*(longitude+hour)-eq)*60000),midnight+Math.round((720-4*(longitude-hour)-eq)*60000)};
    }
}
