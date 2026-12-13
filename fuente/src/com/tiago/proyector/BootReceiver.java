package com.tiago.proyector;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Opens TiagoTV Inicio when the projector starts: ViewSonic's firmware shows its own menu at power-on. Not when
 * another home was chosen with «Siempre» (Herramientas → «Elegir pantalla de inicio»).
 */
public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())) return;
        String home = Apps.defaultHomePackage(c);
        if (!home.isEmpty() && !home.equals(c.getPackageName())) return;
        c.startActivity(new Intent(c, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
}
