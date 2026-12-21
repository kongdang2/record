package io.github.kongdang2.tongbeonyeok;

import android.content.Context;

final class BuildConfigHelper {
    static String version(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; }
        catch (Exception e) { return "0"; }
    }
}
