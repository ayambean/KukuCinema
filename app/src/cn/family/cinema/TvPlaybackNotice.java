package cn.family.cinema;

import android.content.Context;
import android.widget.Button;

/** Connection prompts use the same card while PlaybackGate owns retry and cancellation. */
final class TvPlaybackNotice extends TvNotice {
    private static Icon icon(PlaybackAccess.Failure failure){
        if(failure==null)return Icon.CONNECTING;
        return failure==PlaybackAccess.Failure.OFFLINE||failure==PlaybackAccess.Failure.TIMEOUT?Icon.OFFLINE:Icon.WARNING;
    }
    TvPlaybackNotice(Context c,boolean night,PlaybackAccess.Failure failure,Runnable retry,Runnable back){
        super(c,night,icon(failure),failure==null?"正在连接服务器…":failure.title,
            failure==null?"正在检查这一集能否播放，按返回键可取消。":failure.detail);
        boolean checking=failure==null;
        setTag(checking?"source-check":"source-failure");
        title.setTag("source-title");detail.setTag("source-detail");
        Button cancel=action(checking?"取消":"返回","source-back",back);
        if(checking)actions(cancel,cancel);
        else{
            Button again=action("重试播放","source-retry",retry);
            actions(again,again,cancel);
        }
    }
}
