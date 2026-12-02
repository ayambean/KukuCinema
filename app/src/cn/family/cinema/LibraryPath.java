package cn.family.cinema;
/** Convert a user-entered computer folder into the existing slash-separated API path. */
final class LibraryPath {
 static String relative(String base,String input){
  String value=input.trim();boolean windows=base.matches("(?i)^[a-z]:[\\\\/].*");
  String root=windows?base.replace('\\','/'):base;
  if(windows)value=value.replace('\\','/');
  String match=windows?value.toLowerCase(java.util.Locale.ROOT):value;
  String prefix=windows?root.toLowerCase(java.util.Locale.ROOT):root;
  if(!prefix.isEmpty()&&match.equals(prefix))return "";
  if(!prefix.isEmpty()&&match.startsWith(prefix+"/"))value=value.substring(root.length()+1);
  else if(value.startsWith("/")||value.matches("(?i)^[a-z]:.*"))throw new IllegalArgumentException("此位置尚未在电脑上共享，请先在部署助手中配置电影文件夹");
  if(value.isEmpty())return "";
  for(String part:value.split("/",-1))if(part.isEmpty()||part.startsWith(".")||part.indexOf('\\')>=0||part.indexOf('\0')>=0)throw new IllegalArgumentException("请输入共享文件夹内的有效路径");
  return value;
 }
}
