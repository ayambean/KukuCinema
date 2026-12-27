package cn.family.cinema;

import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

final class MacLibrary {
    static String address(String value) throws Exception {
        URI uri=new URI(value.trim()); String host=uri.getHost();
        if(!"http".equals(uri.getScheme())||host==null||!host.matches("[0-9.]+")||uri.getUserInfo()!=null||uri.getQuery()!=null||uri.getFragment()!=null||
            !(uri.getPath().isEmpty()||uri.getPath().equals("/"))||uri.getPort()<1||uri.getPort()>65535)
            throw new IllegalArgumentException("请输入 服务器 的局域网地址，例如 http://192.168.50.10:8766");
        InetAddress ip=InetAddress.getByName(host);
        if(!(ip instanceof Inet4Address)||!ip.isSiteLocalAddress())throw new IllegalArgumentException("服务器 地址必须是家庭局域网 IPv4 地址");
        return "http://"+ip.getHostAddress()+":"+uri.getPort();
    }
    static JSONObject request(String base,String endpoint,String token,JSONObject body) throws Exception {
        HttpURLConnection c=(HttpURLConnection)new URL(address(base)+endpoint).openConnection(Proxy.NO_PROXY);
        c.setConnectTimeout(4000);c.setReadTimeout(endpoint.equals("/v1/metadata")?45000:endpoint.equals("/v1/thumbnail")?22000:endpoint.equals("/v1/preview")?35000:endpoint.equals("/v1/chapters")?10000:7000);c.setInstanceFollowRedirects(false);
        c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");
        if(!token.isEmpty())c.setRequestProperty("Authorization","Bearer "+token);
        byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8);c.setFixedLengthStreamingMode(bytes.length);
        try {
            try(OutputStream out=c.getOutputStream()){out.write(bytes);}
            int code=c.getResponseCode();InputStream source=code==200?c.getInputStream():c.getErrorStream();
            if(source==null)throw new IOException("服务器片库返回异常，请检查地址");
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            try(InputStream in=source){byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(out.size()+n>1048576)throw new IOException("片库目录过大，请分文件夹整理");out.write(buf,0,n);}}
            JSONObject result=new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8));
            if(code!=200)throw new IOException(result.optString("error","服务器片库连接失败"));return result;
        }catch(SocketTimeoutException|ConnectException|NoRouteToHostException e){throw new IOException("服务器片库不在线，请确认 服务器 开机、联网且片库服务运行",e);}
        finally{c.disconnect();}
    }
}
