package com.gathin.tvhome;
import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.AccessibilityEvent;
/** Opens the system confirmation menu only on an explicit local user request. */
public final class PowerMenuService extends AccessibilityService {
    private static PowerMenuService connected;
    @Override protected void onServiceConnected() { super.onServiceConnected(); connected=this; }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}
    @Override public void onInterrupt() {}
    @Override public void onDestroy() { if (connected==this) connected=null; super.onDestroy(); }
    @Override public boolean onUnbind(android.content.Intent intent) { if(connected==this) connected=null; return super.onUnbind(intent); }
    static boolean showPowerDialog() {
        try { return connected!=null && connected.performGlobalAction(GLOBAL_ACTION_POWER_DIALOG); }
        catch(RuntimeException e) { return false; }
    }
}
