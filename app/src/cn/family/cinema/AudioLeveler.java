package cn.family.cinema;

import android.media.audiofx.AudioEffect;
import android.media.audiofx.DynamicsProcessing;
import android.os.Build;

/** Session-local attenuation-only dynamic compression. Never changes system volume. */
final class AudioLeveler implements AutoCloseable {
    interface Status {void changed(String text);}
    interface Processor {boolean enable();void control(java.util.function.Consumer<Boolean> listener);void release();}
    interface Factory {Processor create(int session)throws Exception;}
    private final Status status;private final Factory factory;private Processor processor;private int generation;
    AudioLeveler(Status status){this(status,session->new AndroidProcessor(session));}
    AudioLeveler(Status status,Factory factory){this.status=status;this.factory=factory;}
    static DynamicsProcessing.Config configuration(){
        DynamicsProcessing.Mbc mbc=new DynamicsProcessing.Mbc(true,true,1);
        // Fast attack, gradual release, no makeup gain and no upward expansion.
        mbc.setBand(0,new DynamicsProcessing.MbcBand(true,22000,3,350,6,-28,6,-80,1,0,0));
        return new DynamicsProcessing.Config.Builder(DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,2,false,0,true,1,false,0,true)
            .setInputGainAllChannelsTo(0).setMbcAllChannelsTo(mbc)
            .setLimiterAllChannelsTo(new DynamicsProcessing.Limiter(true,true,0,1,120,20,-18,0)).build();
    }
    void start(int session,boolean enabled){
        close();if(!enabled){status.changed("本次播放未启用音量均衡");return;}
        final int ticket=generation;
        try{if(session<=0)throw new IllegalArgumentException("No audio session");processor=factory.create(session);if(!processor.enable())throw new IllegalStateException("Effect unavailable");
            processor.control(control->{if(ticket==generation)status.changed(control?"本次播放已启用动态音量均衡":"本次均衡未生效：音频处理被系统接管");});
            status.changed("本次播放已启用动态音量均衡");
        }catch(Exception|LinkageError unsupported){close();status.changed("本次均衡未生效：设备或音频输出不支持");}
    }
    @Override public void close(){generation++;Processor old=processor;processor=null;if(old!=null)try{old.release();}catch(Exception ignored){}}
    private static final class AndroidProcessor implements Processor {
        final DynamicsProcessing effect;
        AndroidProcessor(int session){if(Build.VERSION.SDK_INT<28)throw new UnsupportedOperationException();effect=new DynamicsProcessing(0,session,configuration());}
        public boolean enable(){return effect.hasControl()&&effect.setEnabled(true)==AudioEffect.SUCCESS&&effect.getEnabled();}
        public void control(java.util.function.Consumer<Boolean> listener){effect.setControlStatusListener((e,control)->listener.accept(control));}
        public void release(){effect.release();}
    }
}
