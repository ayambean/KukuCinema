package cn.family.cinema;

/** Monotonic recovery with quick explicit retry and at most two radio cycles per outage. */
final class NetworkRecoveryPolicy {
    enum Action { NONE, ENABLE, RECONNECT, RESTART }
    private long outage=-1,lastAttempt=-1,lastRestart=-1;
    private int attempts,restarts;
    private boolean enabledOnce,manual;
    void manualRetry(){reset();enabledOnce=false;manual=true;}
    void reset(){outage=-1;lastAttempt=-1;lastRestart=-1;attempts=0;restarts=0;manual=false;}
    Action next(long now,boolean awake,boolean allowed,boolean lan,boolean radio,boolean changing,boolean airplane,boolean bootEnable,boolean playing,boolean restartAllowed){
        if(!awake||!allowed||airplane||lan){reset();return Action.NONE;}
        if(outage<0)outage=now;
        if(changing)return Action.NONE;
        if(manual){manual=false;lastAttempt=now;
            if(!radio){enabledOnce=true;return Action.ENABLE;}
            if(restartAllowed&&!playing){restarts++;lastRestart=now;return Action.RESTART;}
            attempts++;return Action.RECONNECT;
        }
        if(!radio){if(bootEnable&&!enabledOnce&&now-outage>=5000){enabledOnce=true;return Action.ENABLE;}return Action.NONE;}
        if(now-outage<5000)return Action.NONE;
        if(now-outage>=60000&&attempts>=3&&restarts<2&&restartAllowed&&!playing&&(lastRestart<0||now-lastRestart>=180000)){
            restarts++;lastRestart=now;lastAttempt=now;return Action.RESTART;
        }
        long interval=attempts<3?15000:restarts<2?30000:300000;
        if(lastAttempt<0||now-lastAttempt>=interval){lastAttempt=now;attempts++;return Action.RECONNECT;}
        return Action.NONE;
    }
}
