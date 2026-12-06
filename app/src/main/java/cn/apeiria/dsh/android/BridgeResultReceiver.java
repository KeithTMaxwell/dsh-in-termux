package cn.apeiria.dsh.android;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class BridgeResultReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        MainActivity activity = MainActivity.active.get();
        if (activity != null) activity.onBridgeResult(intent);
    }
}
