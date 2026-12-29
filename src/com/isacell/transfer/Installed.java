package com.isacell.transfer;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

/** Android avisa aquí cómo va una instalación. */
public class Installed extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        int status = i.getIntExtra("android.content.pm.extra.STATUS", -999);
        if (status == -1) {
            Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (ask != null) c.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } else {
            String why = i.getStringExtra("android.content.pm.extra.STATUS_MESSAGE");
            Toast.makeText(c, status == 0 ? "Instalada" : "No se instaló" + (why == null ? "" : ": " + why), Toast.LENGTH_LONG).show();
        }
    }
}
