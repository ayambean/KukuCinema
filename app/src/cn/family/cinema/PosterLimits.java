package cn.family.cinema;
/** Bound decoded memory using both axes, independent of compressed file size. */
final class PosterLimits {
 static int sample(int width,int height){
  if(width<=0||height<=0||width>32768||height>32768||(long)width*height>40000000L)return 0;
  int sample=1;while(Math.max(width,height)/sample>1200)sample*=2;return sample;
 }
}
