package cn.family.cinema;

/** Pure policy helpers; milliseconds are charged before playback, never reset on app restart. */
public final class Quota {
    private Quota() {}
    public static int minute(String value) {
        if (value == null || !value.matches("\\d{2}:\\d{2}")) throw new IllegalArgumentException("时间格式应为 HH:mm");
        int h = Integer.parseInt(value.substring(0, 2)), m = Integer.parseInt(value.substring(3));
        if (h > 23 || m > 59) throw new IllegalArgumentException("时间超出范围");
        return h * 60 + m;
    }
    public static boolean inWindow(int now, int start, int end) {
        if (start == end) return false;
        return start < end ? now >= start && now < end : now >= start || now < end;
    }
    public static String blocked(boolean configured, boolean rulesSet, boolean locked, boolean clockBack,
                                 boolean inWindow, long usedMs, long sessionMs, int daily, int single) {
        if (!configured) return "请家长先完成手机配对";
        if (!rulesSet) return "请家长先设置观看时间";
        if (clockBack) return "电视时间异常，请联网校时后再观看";
        if (locked) return "家长已暂停观看，休息一下吧";
        if (!inWindow) return "现在是休息时间";
        if (usedMs >= daily * 60000L) return "今天的观看时间用完啦，明天再见";
        if (sessionMs >= single * 60000L) return "这次看够啦，休息后再来";
        return "";
    }
}
